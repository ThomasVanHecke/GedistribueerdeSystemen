# crypto

Reserved module for the Java crypto (JCA/JCE) layer. No implementation yet.

Planned responsibilities (from the Labo3 experiments):
- Message hashing (SHA-256)
- Digital signatures (SHA256withRSA)
- Hybrid encryption (RSA-wrapped AES session key)
- Keystore / certificate handling (JKS, `.p7b`)

This module will be wired into `server` and `client` once implemented.
