# Recomputation Contract — ISO 8583

| Field | Trigger | Algorithm | Notes |
|---|---|---|---|
| Primary bitmap (bytes 4–11) | any field add/remove (fields 2–64) | set bit N for each present field 2–64; set bit 1 iff any field 65–128 present | recomputed automatically during serialize |
| Secondary bitmap (bytes 12–19) | field add/remove in 65–128 | present iff primary bit 1 set; set bit (N-64) per present field 65–128 | conditional block |
| LLVAR length prefix | field value length change | 2 ASCII digits = payload byte length | automatic during serialize |
| LLLVAR length prefix | field value length change | 3 ASCII digits = payload byte length | automatic during serialize |
