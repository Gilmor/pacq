# Recomputation Contract — GICC

| Field | Trigger | Algorithm | Notes |
|---|---|---|---|
| Bitmap, primary and secondary | fields of the message change | one bit per present field; the secondary bitmap is there when a field above 64 is | recomputed automatically during serialize; a value under `BITMAP` is ignored |
| Length of a variable field | its value changes | 2, 3 or 4 EBCDIC digits that count the bytes behind them | recomputed automatically during serialize; for packed BCD it counts bytes, not digits |
| Length of a subfield in BMP 55 and 60 | data of the subfield change | 3 EBCDIC digits: bytes of the data + 2 for the number | recomputed automatically during serialize, outward through nested subfields |
| MAC (BMP 64, 128) | never | n/a | not computed: a changed message keeps the old MAC unless you set a new one |
| PIN block (BMP 52), BMP 53, 57, 110 | never | n/a | not computed |
