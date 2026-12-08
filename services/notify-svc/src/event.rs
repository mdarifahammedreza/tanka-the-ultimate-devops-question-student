use serde::Deserialize;

#[derive(Debug, Deserialize)]
struct RawEvent {
    id: String,
    #[serde(rename = "type")]
    event_type: String,
    data: RawPayment,
}

#[derive(Debug, Deserialize)]
struct RawPayment {
    id: String,
    #[serde(rename = "type")]
    payment_type: String,
    #[serde(default)]
    merchant_id: String,
}

/// A merchant payment event we must notify about.
#[derive(Debug, PartialEq, Eq)]
pub struct MerchantEvent {
    pub event_id: String,
    pub event_type: String,
    pub merchant_id: String,
    pub payment_id: String,
}

#[derive(Debug, PartialEq, Eq)]
pub enum Parsed {
    Merchant(MerchantEvent),
    /// Valid event that is not for a merchant; acked without work.
    Ignored,
    /// Unparseable or incomplete; retrying can never help.
    Invalid(String),
}

pub fn parse(body: &[u8]) -> Parsed {
    let raw: RawEvent = match serde_json::from_slice(body) {
        Ok(r) => r,
        Err(e) => return Parsed::Invalid(format!("bad json: {e}")),
    };
    if raw.data.payment_type != "MERCHANT" {
        return Parsed::Ignored;
    }
    if raw.id.is_empty() || raw.data.merchant_id.is_empty() {
        return Parsed::Invalid("missing event id or merchant_id".into());
    }
    Parsed::Merchant(MerchantEvent {
        event_id: raw.id,
        event_type: raw.event_type,
        merchant_id: raw.data.merchant_id,
        payment_id: raw.data.id,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn body(ptype: &str, merchant: &str) -> Vec<u8> {
        format!(
            r#"{{"id":"e1","type":"payments.completed","created_at":"2026-01-01T00:00:00Z",
"data":{{"id":"p1","type":"{ptype}","merchant_id":"{merchant}","amount_minor":1500}}}}"#
        )
        .into_bytes()
    }

    #[test]
    fn merchant_event_is_parsed() {
        assert_eq!(
            parse(&body("MERCHANT", "m1")),
            Parsed::Merchant(MerchantEvent {
                event_id: "e1".into(),
                event_type: "payments.completed".into(),
                merchant_id: "m1".into(),
                payment_id: "p1".into(),
            })
        );
    }

    #[test]
    fn transfer_is_ignored() {
        assert_eq!(parse(&body("TRANSFER", "")), Parsed::Ignored);
    }

    #[test]
    fn merchant_without_merchant_id_is_invalid() {
        assert!(matches!(parse(&body("MERCHANT", "")), Parsed::Invalid(_)));
    }

    #[test]
    fn garbage_is_invalid() {
        assert!(matches!(parse(b"nope"), Parsed::Invalid(_)));
    }
}
