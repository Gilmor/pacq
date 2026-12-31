# Security Policy

## PCI DSS Non-Claim

**PACQ makes no PCI DSS compliance claim.**

PACQ is a binary-protocol serialization/deserialization library. It provides tools for parsing and building payment-protocol messages (ISO 8583, EMV TLV), but it does not implement, certify, or guarantee compliance with any version of the Payment Card Industry Data Security Standard (PCI DSS). Adopters integrating PACQ into payment systems must engage their own Qualified Security Assessor (QSA) or internal assessor to determine applicability, perform gap analysis, and satisfy all applicable PCI DSS requirements independently.

## Supported Versions

PACQ is pre-1.0 (0.x.y — breaking changes allowed per SemVer). Security fixes are applied to the latest release only.

| Version  | Supported |
|----------|-----------|
| 0.x.y    | Yes (latest patch) |

## Reporting a Vulnerability

**Please do NOT open a public GitHub issue for security vulnerabilities.**

To report a security vulnerability, contact the maintainer privately:

- **Email:** info@pacq.dev
- **Subject line:** `[SECURITY] <brief description>`
- **PGP:** Not yet available; plaintext email is acceptable for initial contact.

Please include:
1. Description of the vulnerability and its potential impact.
2. Steps to reproduce (minimal reproducer preferred).
3. Any suggested mitigations or patches.

## Response SLA

- **Acknowledgement:** Within 5 business days of receipt.
- **Initial assessment:** Within 10 business days.
- **Patch timeline:** Coordinated with the reporter based on severity; critical issues targeted within 30 days.

## Coordinated Disclosure

PACQ follows a coordinated disclosure model:

1. Report received → acknowledgement within 5 business days.
2. Maintainer investigates and develops a fix.
3. Reporter is notified before public disclosure.
4. Public disclosure occurs after a patch release is available, or after a maximum 90-day embargo from the initial report date (whichever comes first).
5. Credit is given to the reporter in the release notes unless anonymity is requested.

We ask reporters to honor the embargo period to allow users time to upgrade before details are public.
