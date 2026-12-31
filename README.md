# PACQ

PACQ is a Java library for reading and writing binary payment messages: ISO 8583 and EMV TLV.

> Not released yet: there is no artifact on Maven Central, and the API can still change.

## Example

Reads one field of an ISO 8583 message. The message is invented: type `1200` and a bitmap that announces fields 3, 4, 11 and 41.

```java
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.iso8583.Iso8583Fields;
import dev.pacq.iso8583.Iso8583Spec;

import java.util.HexFormat;

public final class Quickstart {

    public static void main(String[] args) {
        byte[] wire = HexFormat.of().parseHex(
                "31323030"                       // message type "1200"
                + "3020000000800000"             // primary bitmap: fields 3, 4, 11, 41
                + "303030303030"                 // field 3, processing code
                + "303030303030303132353530"     // field 4, amount "000000012550"
                + "303030343137"                 // field 11, trace number
                + "5445524D30303031");           // field 41, terminal ID "TERM0001"

        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(PacqBuf.wrap(wire));
        String amount = result.message()
                .flatMap(message -> message.get(Iso8583Fields.F004_AMOUNT))
                .getOrElse("<absent>");

        System.out.println("F004 amount: " + amount);
    }
}
```

It prints `F004 amount: 000000012550`.

`Iso8583Spec` knows a few fields. Declare the fields of your own dialect with `FieldTable`, for reading and writing; EMV data in a field, such as field 55, is a `NestedField`.

## Modules

| Module | Content |
|---|---|
| `pacq-core` | buffer, typed messages, specs, errors and the parse trace |
| `pacq-iso8583` | ISO 8583: bitmap, field forms, tables of fields |
| `pacq-tlv-emv` | EMV tags in BER-TLV |
| `pacq-trace-jackson` | the parse trace as JSON, see [the schema](docs/trace-json-schema.md) |
| `pacq-bom` | versions of the modules and their dependencies |
| `pacq-test-fixtures` | test helpers of this repository, not published |

## Build

`./mvnw verify` with a JDK 17 or newer.

## Security

PACQ makes no PCI DSS compliance claim, see [SECURITY.md](SECURITY.md).

## License

Apache License 2.0, see [LICENSE](LICENSE).
