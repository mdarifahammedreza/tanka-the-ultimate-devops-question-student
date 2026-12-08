import { buildSchema } from 'graphql';

export const typeDefs = `
  type User { id: ID!, email: String!, full_name: String!, kyc_tier: Int!, created_at: String! }
  type Wallet { id: ID!, owner_id: ID!, currency: String!, balance_minor: Float!, created_at: String! }
  type LedgerEntry { id: ID!, txn_id: ID!, wallet_id: ID!, amount_minor: Float!, reference: String!, created_at: String! }
  type Payment {
    id: ID!, type: String!, status: String!, user_id: ID!, from_wallet_id: ID!, to_wallet_id: ID!,
    merchant_id: String!, amount_minor: Float!, currency: String!, note: String!, risk_score: Int!,
    risk_decision: String!, failure_reason: String!, ledger_txn_id: String!, created_at: String!, updated_at: String!
  }
  type Delivery {
    id: ID!, event_id: ID!, event_type: String!, merchant_id: ID!, payment_id: ID!, status: String!,
    attempts: Int!, last_http_status: Int!, last_error: String!, created_at: String!, updated_at: String!
  }

  input TransferInput {
    idempotencyKey: String!, fromWalletId: ID!, toWalletId: ID!, amountMinor: Int!, currency: String!, note: String
  }
  input PayMerchantInput {
    idempotencyKey: String!, fromWalletId: ID!, merchantId: ID!, amountMinor: Int!, currency: String!, note: String
  }

  type Query {
    me: User!
    wallets: [Wallet!]!
    wallet(id: ID!): Wallet!
    entries(walletId: ID!, limit: Int): [LedgerEntry!]!
    payments(limit: Int): [Payment!]!
    payment(id: ID!): Payment!
    deliveries(merchantId: ID!, limit: Int): [Delivery!]!
  }
  type Mutation {
    transfer(input: TransferInput!): Payment!
    payMerchant(input: PayMerchantInput!): Payment!
  }
`;

export const schema = buildSchema(typeDefs);
