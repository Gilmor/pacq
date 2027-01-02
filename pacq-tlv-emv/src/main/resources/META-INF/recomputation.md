# Recomputation Contract — EMV BER-TLV

| Field | Trigger | Algorithm | Notes |
|---|---|---|---|
| TLV length octet(s) | value byte-length change | short form if len ≤ 127 (1 octet); else long form: 0x80 \| (number of length octets), then big-endian length | recomputed automatically during serialize (the primitive's self-describing `Layer` derives its own length octets from the current value length on every call — no separate hook); in hex text the length counts octets, not characters |
| Constructed template length | any child TLV add/remove/resize | length = sum of encoded child TLV item byte-lengths; parent length octets then re-encoded per the length rule above | cascades outward through nested templates: the length octets are a prefix of the template's field, and their writer gets the length of the encoded content on every serialize |
| Tag octet(s) | never (tag is identity, not derived) | n/a | tags are fixed per field key |
