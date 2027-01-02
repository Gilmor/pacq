# PACQ

PACQ is a Java library that reads and writes binary payment messages: ISO 8583, and EMV data in BER-TLV.
You describe the fields of your dialect once and get typed values, precise errors and a readable print of a message, with the fields you mark as card data masked:

```text
STRUCTURE @0+78
+-- DATA #MTI @0+4 0200
+-- DATA #BITMAP @4+8 5000000000000200
+-- DATA #2 "PAN" @12+18 4111110000001111
+-- DATA #4 "Amount" @30+12 000000012300
`-- STRUCTURE #55 "Chip data" @42+36
    +-- DATA #9F02 @45+9 000000012300
    +-- DATA #9F36 @54+5 0042
    `-- DATA #57 @59+19 [hidden]
```

`@12+18` means 18 bytes from offset 12, the length prefix included.

## Install

Java 17 or newer.

Maven:

```xml
<dependency>
    <groupId>dev.pacq</groupId>
    <artifactId>pacq-iso8583</artifactId>
    <version>0.2.0</version>
</dependency>
<dependency>
    <groupId>dev.pacq</groupId>
    <artifactId>pacq-tlv-emv</artifactId>
    <version>0.2.0</version>
</dependency>
```

Gradle:

```groovy
implementation 'dev.pacq:pacq-iso8583:0.2.0'
implementation 'dev.pacq:pacq-tlv-emv:0.2.0'
```

`pacq-tlv-emv` is needed only for EMV data.

## Example

An invented bank sends a card number, an amount and EMV data in field 55. The imports are in the [complete example](pacq-iso8583/src/test/java/dev/pacq/example), which every build runs.

### 1. Describe the fields

```java
final class MyBank {
    static final FieldKey<MyBank, String> PAN = FieldKey.of(2);
    static final FieldKey<MyBank, String> AMOUNT = FieldKey.of(4);
    static final FieldKey<MyBank, Message<EmvBerTlvSpec>> CHIP = FieldKey.of(55);

    static final FieldTable<MyBank> TABLE = FieldTable.<MyBank>builder(new MyBank())
            .field(PAN, "PAN", TextField.variable(2, 19).digits())
            .censor(FieldSensitivity.custom(SensitivityMasks.pan()))
            .field(AMOUNT, "Amount", TextField.fixed(12).digits())
            .censor(FieldSensitivity.none())
            .field(CHIP, "Chip data", NestedField.variable(3, 255, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec))
            .censor(FieldSensitivity.none())
            .build();
}
```

`variable(2, 19)` is a value of up to 19 characters behind a length of 2 digits. The key gives the type of the value: `PAN` is a `String`, `CHIP` is a nested message. The two `EmvBerTlvSpec::childSpec` read and write the EMV data. `new MyBank()` only marks which dialect the keys belong to.

### 2. Write a message

`hex` is `java.util.HexFormat.of()`.

```java
Message<EmvBerTlvSpec> chip = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
        .withField(EmvTags.TAG_9F02_AMOUNT_AUTHORISED, hex.parseHex("000000012300"))
        .withField(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER, hex.parseHex("0042"))
        .withField(EmvTags.TAG_57_TRACK2_EQUIVALENT_DATA, hex.parseHex("4111111111111111d30122010000000000"))
        .build();

Message<MyBank> request = MyBank.TABLE.message("0200")
        .withField(MyBank.PAN, "4111111111111111")
        .withField(MyBank.AMOUNT, "000000012300")
        .withField(MyBank.CHIP, chip)
        .build();
```

```java
Outcome<byte[]> wire = MyBank.TABLE.serialize(request);
```

The bitmap and the lengths are computed. [`Outcome`](https://outcome.gil.cz) holds the bytes or an error; a value that does not fit does not throw.

### 3. Read a message

`received` is the `byte[]` with the message.

```java
ParseResult<MyBank> result = MyBank.TABLE.parse(PacqBuf.wrap(received));

Option<byte[]> counter = result.message()
        .flatMap(message -> message.get(MyBank.CHIP))
        .flatMap(chip -> chip.get(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER));
```

For the message above, `counter` holds the bytes `00 42`. `Option` comes from [Vavr](https://www.vavr.io).

### 4. Print it

```java
PacqBuf source = PacqBuf.wrap(received);
String tree = new AsciiArtExporter().render(Trace.of(MyBank.TABLE.parse(source), source));
```

This is the print at the top of this page. `pacq-trace-jackson` gives the same tree as JSON, without the place of an error, see [its schema](docs/trace-json-schema.md).

## When a message is wrong

A malformed message does not throw either. The result holds the error, and the tree keeps the fields read before it. Bytes left after the last field are not an error, they are an `UNKNOWN` node. The same message without its last 5 bytes prints as:

```text
STRUCTURE @0+73
+-- DATA #MTI @0+4 0200
+-- DATA #BITMAP @4+8 5000000000000200
+-- DATA #2 "PAN" @12+18 4111110000001111
+-- DATA #4 "Amount" @30+12 000000012300
`-- UNKNOWN @42+31 *******************************
!! parse failed at byte offset 45
```

A value that does not fit its field is not written:

```java
Outcome<byte[]> refused = MyBank.TABLE.serialize(request.with(MyBank.AMOUNT, "123.00"));
```

The error names the field, not the value:

```text
serialize: field 4 (Amount): text(12): expected 12 characters, got 6
```

## GICC

`pacq-gicc` has the fields of GICC 4.3e, the German ISO 8583 dialect for card authorisation at the point of sale, so there is nothing to describe. It is not released yet. `GICC` is a `GiccSpec.standard()`; keep it, each call builds a new one.

```java
Outcome<byte[]> wire = GICC.serialize(GICC.message("0800").withField(GiccSpec.STAN, "000001").build());
```

`GiccSpec` has a key for each of its 46 fields. Field 55 (chip data), 57, 60 (additional data) and 97 are nested messages. Field 55 has the EMV data under subfield numbers, not in BER-TLV.

```java
ParseResult<GiccSpec> result = GICC.parse(PacqBuf.wrap(received));

Option<String> indicator = result.message()
        .flatMap(message -> message.get(GiccSpec.ADDITIONAL_DATA))
        .flatMap(additional -> additional.get(AdditionalData.ECOMMERCE_INDICATOR));
```

`GiccSpec.extend()` adds what 4.3e does not have: fields, and subfields of the fields 55 and 60. What 4.3e has cannot be changed or left out.

```java
static final class Loyalty {
    static final FieldKey<Loyalty, String> CARD_LEVEL = FieldKey.of(1);

    static final GiccSubfieldTable<Loyalty> TABLE = GiccSubfieldTable.<Loyalty>builder(new Loyalty())
            .text(CARD_LEVEL, "Card level").censor(FieldSensitivity.none())
            .build();
}

static final class Partner {
    static final FieldKey<GiccSpec, String> PARTNER_DATA = FieldKey.of(112);
    static final FieldKey<ChipData, byte[]> PARTNER_TAG = FieldKey.of(60);
    static final FieldKey<AdditionalData, String> PARTNER_FLAG = FieldKey.of(81);
    static final FieldKey<AdditionalData, Message<Loyalty>> LOYALTY = FieldKey.of(82);

    static final GiccSpec SPEC = GiccSpec.extend()
            .field(PARTNER_DATA, "Partner data", TextField.variable(3, 999)).censor(FieldSensitivity.none())
            .chipData(table -> table.bytes(PARTNER_TAG, "Partner tag"))
            .additionalData(table -> table
                    .text(PARTNER_FLAG, "Partner flag").censor(FieldSensitivity.none())
                    .nested(LOYALTY, "Loyalty", Loyalty.TABLE).censor(FieldSensitivity.none()))
            .build();
}
```

- Texts are in the code page IBM1047, field 44 in ASCII. `withCharset` takes another code page; the specification does not say which EBCDIC it means.
- Not broken down: the terminal configuration in the subfields 61 to 95 of field 55, and the fields 43, 54, 61 and 110.
- MAC and PIN are not computed or verified, and nothing checks which fields a message must have or which values are allowed.
- Content of field 55, 57 or 60 that cannot be read does not fail the message. Its bytes are kept under `NestedField.UNREADABLE`.

## Card data in the print

- In a `FieldTable`, the message type and the bitmap print in clear, and a field without `censor` prints as stars, so a forgotten declaration hides the value. **With `BitmapWalker` or `PacqSpec` a field without `censor` prints in clear.**
- `SensitivityMasks.pan()` keeps the first 6 and the last 4 digits and prints zeros between them; of a value up to 10 digits it keeps only the last 4. It is for a card number as text: on a value with two digits in a byte, such as a `BcdField`, it shows up to 8 of the last digits. Use `masked()` or `hidden()` there.
- `SensitivityMasks.track2()` is for ASCII text only. **Over an EBCDIC code page or a `BcdField` it leaves the end of the track 2 data readable.** Use `hidden()` there.
- EMV tags 56, 57 and 9F6B are hidden, 5A and 9F26 masked. **In a field declared with `none()`, as in the example, other tags print in clear**, for example the cardholder name 5F20, the expiry date 5F24, the track data 9F1F and 9F20, and PIN data 99. Pass the sensitivity of further tags to `EmvBerTlvSpec.parse` or `childSpec`.
- Do not put `custom` on a field with EMV data: its mask replaces the stars of 5A and 9F26 and can show a part of the card number. Use `none()`, `masked()` or `hidden()`.
- In `pacq-gicc`, of the card number only the first 6 and the last 4 digits are shown, of one up to 10 digits only the last 4. Track 2, the PIN block and the CVV2 are hidden. Masked are the expiry date, field 110, the application cryptogram, the issuer scripts, data on the cardholder and every subfield that is not declared, among others. The payment account reference (PAR) prints in clear. What each class masks is in its Javadoc.
- Bytes that were not read print as stars, unless you ask for `UnknownBytes.SHOWN`.

Masking goes by field number and tag, and covers values only. **In a message with a wrong bitmap or length, card data can be read as another field, or as an EMV tag, and print in clear.** Treat the print of a message you do not trust as card data. Values you take from a `Message` are never masked.

## What it does not do yet

`FieldTable` covers messages with a message type in ASCII or packed BCD, a binary bitmap for fields 2 to 128, raw bytes, digits in packed BCD, text in ASCII, EBCDIC and some other single-byte code pages, such as ISO 8859-2, and lengths in ASCII or EBCDIC digits. It does not read or write:

- lengths in BCD or binary,
- a message type in EBCDIC,
- a bitmap in hexadecimal text.

`BitmapWalker` is the lower level for reading other layouts, for example a bitmap in hexadecimal text; it does not compute the bitmap of a new message. PACQ handles the message only: no network connection, no length header in front of a message, no cryptography.

## Modules

| Module | Content |
|---|---|
| `pacq-core` | buffer, typed messages, specs, errors and the parse trace |
| `pacq-iso8583` | ISO 8583: bitmap, field forms (text, packed BCD, raw bytes, nested formats), tables of fields |
| `pacq-ber-tlv` | BER-TLV with a table of your own tags, in binary or in hex text |
| `pacq-tlv-emv` | EMV tags in BER-TLV, in binary or in hex text |
| `pacq-gicc` | the fields and subfields of GICC 4.3e |
| `pacq-trace-jackson` | the parse trace as JSON |
| `pacq-bom` | the versions of the modules above, for `dependencyManagement` |
| `pacq-test-fixtures` | test helpers of this repository, not published |

## Build

`./mvnw verify` with a JDK 17 or newer. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Security

PACQ makes no PCI DSS compliance claim. How to report a vulnerability: [SECURITY.md](SECURITY.md).

## License

Apache License 2.0, see [LICENSE](LICENSE).
