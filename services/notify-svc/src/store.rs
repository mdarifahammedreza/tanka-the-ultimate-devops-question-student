use anyhow::Result;
use async_trait::async_trait;
use chrono::{SecondsFormat, Utc};
use futures::TryStreamExt;
use mongodb::bson::{doc, oid::ObjectId};
use mongodb::options::{IndexOptions, ReturnDocument};
use mongodb::{Client, Collection, IndexModel};
use serde::{Deserialize, Serialize};

use crate::event::MerchantEvent;

pub const PENDING: &str = "PENDING";
pub const DELIVERED: &str = "DELIVERED";
pub const FAILED: &str = "FAILED";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Delivery {
    #[serde(rename = "_id")]
    pub id: ObjectId,
    pub event_id: String,
    pub event_type: String,
    pub merchant_id: String,
    pub payment_id: String,
    pub status: String,
    pub attempts: i32,
    pub last_http_status: i32,
    pub last_error: String,
    pub created_at: String,
    pub updated_at: String,
}

impl Delivery {
    pub fn is_final(&self) -> bool {
        self.status == DELIVERED || self.status == FAILED
    }
}

/// Result of one send attempt, as persisted.
pub struct AttemptRecord<'a> {
    pub status: &'a str,
    pub attempts: i32,
    pub http_status: i32,
    pub error: &'a str,
}

#[async_trait]
pub trait DeliveryStore: Send + Sync {
    /// Idempotent on (merchant_id, event_id): returns the existing doc on redelivery.
    async fn upsert_pending(&self, ev: &MerchantEvent) -> Result<Delivery>;
    async fn record_attempt(&self, merchant_id: &str, event_id: &str, r: AttemptRecord<'_>)
        -> Result<()>;
    async fn list(&self, merchant_id: &str, limit: i64) -> Result<Vec<Delivery>>;
    async fn ping(&self) -> Result<()>;
}

pub struct MongoStore {
    client: Client,
    coll: Collection<Delivery>,
}

fn now() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

impl MongoStore {
    pub async fn connect(url: &str) -> Result<Self> {
        let client = Client::with_uri_str(url).await?;
        let coll = client.database("notify").collection::<Delivery>("deliveries");
        let store = Self { client, coll };
        store.ensure_indexes().await?;
        Ok(store)
    }

    // Both indexes lead with merchant_id so they work under a hashed merchant_id shard key.
    async fn ensure_indexes(&self) -> Result<()> {
        let unique = IndexModel::builder()
            .keys(doc! {"merchant_id": 1, "event_id": 1})
            .options(IndexOptions::builder().unique(true).build())
            .build();
        let listing = IndexModel::builder()
            .keys(doc! {"merchant_id": 1, "created_at": -1})
            .build();
        self.coll.create_indexes(vec![unique, listing]).await?;
        Ok(())
    }

    async fn upsert_once(&self, ev: &MerchantEvent) -> Result<Delivery, mongodb::error::Error> {
        let ts = now();
        let filter = doc! {"merchant_id": &ev.merchant_id, "event_id": &ev.event_id};
        let insert = doc! {
            "event_type": &ev.event_type,
            "payment_id": &ev.payment_id,
            "status": PENDING,
            "attempts": 0,
            "last_http_status": 0,
            "last_error": "",
            "created_at": &ts,
            "updated_at": &ts,
        };
        let doc = self
            .coll
            .find_one_and_update(filter, doc! {"$setOnInsert": insert})
            .upsert(true)
            .return_document(ReturnDocument::After)
            .await?;
        doc.ok_or_else(|| mongodb::error::Error::custom("upsert returned no document"))
    }
}

#[async_trait]
impl DeliveryStore for MongoStore {
    async fn upsert_pending(&self, ev: &MerchantEvent) -> Result<Delivery> {
        match self.upsert_once(ev).await {
            Ok(d) => Ok(d),
            // Two concurrent upserts can race on the unique index; the retry finds the winner.
            Err(_) => Ok(self.upsert_once(ev).await?),
        }
    }

    async fn record_attempt(
        &self,
        merchant_id: &str,
        event_id: &str,
        r: AttemptRecord<'_>,
    ) -> Result<()> {
        let filter = doc! {"merchant_id": merchant_id, "event_id": event_id};
        let update = doc! {"$set": {
            "status": r.status,
            "attempts": r.attempts,
            "last_http_status": r.http_status,
            "last_error": r.error,
            "updated_at": now(),
        }};
        self.coll.update_one(filter, update).await?;
        Ok(())
    }

    async fn list(&self, merchant_id: &str, limit: i64) -> Result<Vec<Delivery>> {
        let cursor = self
            .coll
            .find(doc! {"merchant_id": merchant_id})
            .sort(doc! {"created_at": -1})
            .limit(limit)
            .await?;
        Ok(cursor.try_collect().await?)
    }

    async fn ping(&self) -> Result<()> {
        self.client
            .database("notify")
            .run_command(doc! {"ping": 1})
            .await?;
        Ok(())
    }
}
