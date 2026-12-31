# Changelog

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). In versions 0.x.y the API can change between minor versions.

## [Unreleased]

First public version, 0.1.0.

### Added

- `pacq-core`: typed messages, layers for text, digits, packed BCD and raw bytes, errors with the byte offset, and the parse trace as a printed tree.
- `pacq-iso8583`: `FieldTable` declares the fields of an ISO 8583 dialect for reading and writing, `NestedField` puts another format into a field, `BitmapWalker` is the lower level for reading other layouts. `Iso8583Spec` is a ready dialect of eight common fields.
- `pacq-tlv-emv`: EMV data in BER-TLV, read and written, with nested templates and repeated tags.
- `pacq-trace-jackson`: the parse trace as JSON.
- `pacq-bom`: versions of the modules and their dependencies.
- Card data is masked in the parse trace. What this covers and what not is in [SECURITY.md](SECURITY.md).

### Known limits

- `FieldTable` has no form for raw bytes of a variable length, packed BCD, EBCDIC, or lengths in BCD or binary, and reads and writes only a binary bitmap.
- In a message with a wrong bitmap or length, card data can be read as another field, or as an EMV tag, and shown in clear.
- The time to read nested EMV data grows with its size times its depth.
