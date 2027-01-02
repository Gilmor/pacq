# Recomputation Contract — BER-TLV

| Field | Trigger | Algorithm | Notes |
|---|---|---|---|
| TLV length octet(s) | value length change | short form if len ≤ 127 (1 octet); else long form: 0x80 \| (number of length octets), then big-endian length | recomputed automatically during serialize from the octets of the value; in hex text the length counts octets, not characters |
| Constructed template length | any child TLV add/remove/resize | length = sum of encoded child TLV item lengths in octets; parent length octets then re-encoded per the length rule above | cascades outward through nested templates on every serialize |
| Tag octet(s) | never (tag is identity, not derived) | n/a | tags are fixed per field key |
