use hmac::{Hmac, Mac};
use sha2::Sha256;

type HmacSha256 = Hmac<Sha256>;

/// Builds the `X-FinLab-Signature` header value: `t=<unix>,v1=<hex hmac>`.
pub struct Signer;

impl Signer {
    pub fn header_value(secret: &str, timestamp: i64, body: &[u8]) -> String {
        let mut mac = HmacSha256::new_from_slice(secret.as_bytes())
            .expect("HMAC accepts keys of any length");
        mac.update(timestamp.to_string().as_bytes());
        mac.update(b".");
        mac.update(body);
        format!("t={},v1={}", timestamp, hex::encode(mac.finalize().into_bytes()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn matches_known_vector() {
        // Reference value computed independently with Python hmac/hashlib.
        let got = Signer::header_value("whsec_test", 1_700_000_000, br#"{"id":"e1"}"#);
        assert_eq!(
            got,
            "t=1700000000,v1=6a85cb117c993612a34c72b4cfb5a16baed25a80d26e298ce0e6671320fd07c8"
        );
    }

    #[test]
    fn body_change_changes_signature() {
        let a = Signer::header_value("s", 1, b"a");
        let b = Signer::header_value("s", 1, b"b");
        assert_ne!(a, b);
    }
}
