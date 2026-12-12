-- JZ-17: a phone may register a second P-256 key at enrollment that signs only approvals and
-- sign-ins, and that its Secure Enclave or keystore uses only after Face ID or the passcode.
-- Null for devices without one; they keep signing with their device key.
alter table devices add column approval_public_key text;
