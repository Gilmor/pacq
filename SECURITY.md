# Security Policy

## Reporting a vulnerability

Please do not open a public issue. Write to **info@pacq.dev** with `[SECURITY]` in the subject:

- what the vulnerability is and what it allows,
- the steps or a small program that shows it,
- a fix, if you have one in mind.

Never send real card data. Invented values or public test card numbers are enough.

You get an answer within 10 business days. The details are published once a fixed version is out, at the latest 90 days after your report; please keep them private until then. The release notes name you, unless you ask otherwise.

## Supported versions

Fixes go into the latest release only.

## What PACQ does with card data

PACQ masks card data in the parse trace, that is in the printed tree and in the JSON. It is a help against card data in logs, not a guarantee:

- What a field is comes from its number or tag. In a message with a wrong bitmap or length, card data can be read as another field and shown in clear.
- Masking covers values. Field numbers, EMV and other BER-TLV tags, offsets and lengths are always shown, and in a `FieldTable` also the message type and the bitmap. In content that is not valid BER-TLV, bytes of a card number can be read as a tag and shown, also in a masked or hidden field; in `pacq-gicc` two digits in EBCDIC can be read as a subfield number in the same way.
- A field of a `FieldTable` is masked unless its declaration says otherwise. What you declare with `FieldSensitivity.none()` is shown. With `BitmapWalker` or `PacqSpec` it is the opposite: a field is shown unless you censor it.
- Of the EMV tags, 56, 57 and 9F6B are hidden, and 5A and 9F26 masked. In a field declared with `none()` every other tag is shown unless you set its sensitivity, for example the cardholder name 5F20, the expiry date 5F24, the track data 9F1F and 9F20, and PIN data 99.
- A `custom` mask on a field with EMV data replaces the masking of 5A and 9F26 and can show a part of the card number. On a field with a `BerTlvTable` it replaces the stars of its tags in the same way. Use `none()`, `masked()` or `hidden()` there.
- In `pacq-gicc`, the card number in field 2 is shown with its first 6 and last 4 digits, or the last 4 of up to 10 digits. Track 2 (field 35), the PIN block (52) and the CVV2 (subfield 30 of field 60) are hidden. Fields and subfields that you add, and subfields that are not declared, are masked unless you say otherwise. The Javadoc of `GiccSpec`, `ChipData`, `AdditionalData` and `SecuritySequence` says what else is masked; the rest is shown.
- `UnknownBytes.SHOWN` shows unread bytes in clear, also in a hidden field. It is for test environments only.
- Values in a `Message` and the bytes of a written message are not masked or encrypted, and PACQ does not erase them from memory.

An error for a field of a `FieldTable` names the field and does not contain its value. It can contain the length that was read, or one byte that is not allowed; in a message with a wrong bitmap or length, these can be digits of a card number, or a whole CVV2 if the format sends it as the same kind of digits as a length, as GICC does. For values inside a nested field this is up to the nested format.

PACQ does not throw on a wrong or hostile message, and nesting is limited to 100 levels. It does not recognize every wrong message: bytes after the last field are an `UNKNOWN` node, by default printed as stars, and the parse succeeds, and a wrong bitmap or length can give wrong values without an error. The time to read nested EMV data grows with its size times its depth, so limit the size of a message you do not trust.

## No PCI DSS claim

**PACQ makes no PCI DSS compliance claim.** It reads and writes messages; it is not certified and does not make a system that uses it compliant. Whether and how the requirements apply to your system is for you and your assessor to decide.
