# Changelog

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). In versions 0.x.y the API can change between minor versions.

## [Unreleased]

### Added

- `pacq-gicc`: a new module that reads and writes messages of GICC 4.3e, the German ISO 8583 dialect for card authorisation at the point of sale. `GiccSpec` has its 46 fields, `ChipData` and `AdditionalData` the subfields of the fields 55 and 60. `GiccSpec.extend()` adds fields and subfields that 4.3e does not have. The terminal configuration in field 55 and the fields 43, 54, 61 and 110 are not broken down, and MAC and PIN are not computed.
- `pacq-iso8583`: `BcdField` declares a field of digits in packed BCD, with a fixed or variable number of digits, or as track 2 data.
- `pacq-iso8583`: `FieldTable.Builder.messageType` sets a message type in packed BCD, and `lengthPrefixes` sets lengths in EBCDIC digits. Without them a table reads and writes ASCII as before.
- `pacq-core`: `Layers.text` supports the EBCDIC code pages IBM037, IBM273, IBM500 and IBM1047, and so do `TextField`, `FieldTable` and `BerTlvTable`.

### Changed

- `pacq-iso8583`: the error of `TextField.digits()` says "digit", not "ASCII digit", because the field can be in EBCDIC.

## [0.2.0] - 2027-01-02

### Added

- `pacq-ber-tlv`: `BerTlvTable` declares the tags of your own BER-TLV content for reading and writing, with templates. `asHexText()` is for content sent as hex characters.
- `pacq-tlv-emv`: `EmvBerTlvSpec.asHexText()` reads and writes EMV data sent as hex characters.
- `pacq-iso8583`: with `NestedField.keepUnreadable()` a content that its format cannot read does not fail the message. Its bytes are kept under `NestedField.UNREADABLE`, never shown, and written back unchanged.
- `pacq-core`: a layer can give the text a trace shows for its value, `Layer.displayText`.

### Changed

- `pacq-core`: a trace shows the result of a custom mask as text also when the text of the field was sent as hex characters.

## [0.1.0] - 2027-01-01

First public version.

### Added

- `pacq-core`: typed messages, layers for text, digits, packed BCD and raw bytes, errors with the byte offset, and the parse trace as a printed tree.
- `pacq-iso8583`: `FieldTable` declares the fields of an ISO 8583 dialect for reading and writing, `NestedField` puts another format into a field, `BitmapWalker` is the lower level for reading other layouts. `Iso8583Spec` is a ready dialect of eight common fields.
- `pacq-tlv-emv`: EMV data in BER-TLV, read and written, with nested templates and repeated tags.
- `pacq-trace-jackson`: the parse trace as JSON.
- `pacq-bom`: the versions of the modules above, for `dependencyManagement`.
- Card data is masked in the parse trace. What this covers and what not is in [SECURITY.md](SECURITY.md).

### Known limits

- `FieldTable` has no form for packed BCD, EBCDIC, or lengths in BCD or binary, and reads and writes only a binary bitmap.
- In a message with a wrong bitmap or length, card data can be read as another field, or as an EMV tag, and shown in clear.
- The time to read nested EMV data grows with its size times its depth.
