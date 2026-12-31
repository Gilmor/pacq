# PACQ Trace JSON Schema

This document describes the JSON schema produced by `dev.pacq.trace.jackson.JacksonTraceSerializer`
(the `pacq-trace-jackson` module's implementation of `dev.pacq.core.trace.TraceSerializer`).
It is the stable, documented contract a downstream tool (e.g. a trace viewer)
can rely on to consume PACQ traces without depending on any PACQ Java type.

## Versioning policy

**The schema is stable post-v1.0. Any schema change is a breaking-change event requiring a major
version bump.** The current schema version is `2` (`TraceNode.SCHEMA_VERSION`), emitted once at the
document envelope as the `schemaVersion` field. Consumers should check `schemaVersion` and reject
(or explicitly migrate) documents carrying a version they do not understand.

Version 2 added `occurrence`, `name`, `valueOffset`, `valueLength` and `prefixes`, and changed
`displayValue`: it no longer contains the prefixes, and a text value is shown as text, not as hex.

## Envelope

The document root is a single JSON object with exactly two fields:

| Field           | Type   | Description                                                        |
|-----------------|--------|----------------------------------------------------------------------|
| `schemaVersion` | int    | The trace schema version, emitted once at the document root (not per node). |
| `root`          | object | The root trace node (see "Node object" below), recursively containing the full trace tree. |

## Node object

Every node in the tree — including `root` and every entry in a `children` array — is a JSON object
with the following fields, in this exact, fixed order:

| Field          | Type            | Description                                                                                   |
|----------------|-----------------|-------------------------------------------------------------------------------------------------|
| `type`         | string          | The node's type token — one of the seven `TraceNodeType` values: `DATA`, `STRUCTURE`, `LENGTH`, `SEPARATOR`, `PADDING`, `CHECKSUM`, `UNKNOWN`. |
| `fieldId`      | string or null  | The declared field identifier as text, or JSON `null` for structural/synthetic nodes that carry no field identifier (e.g. a structural container root, or an `UNKNOWN` filler node). The key is always present; only its value varies. |
| `occurrence`   | int (&ge; 1)    | Which occurrence of the field in its message this is. A repeated field has the same `fieldId` and the next `occurrence`. `1` for a node without a `fieldId`. |
| `name`         | string or null  | The declared human-readable field name, or JSON `null`.                                        |
| `offset`       | int (&ge; 0)    | The absolute byte offset of this node's range, prefixes included, within the parsed buffer.    |
| `length`       | int (&ge; 0)    | The byte length of this node's range, prefixes included.                                       |
| `valueOffset`  | int (&ge; 0)    | The absolute byte offset of the value, right after the prefixes.                               |
| `valueLength`  | int (&ge; 0)    | The byte length of the value.                                                                  |
| `prefixes`     | array           | The prefixes at the start of the node in wire order, each an object with `kind` (`LENGTH`, `SEPARATOR` or `TAG`), `offset` (absolute) and `length`. Empty (`[]`) when the whole node is the value. |
| `displayValue` | string          | The value without its prefixes, masked by the sensitivity of the field: decoded text when the value is text, otherwise uppercase hex; `*` per byte for a masked field, `[hidden]` for a hidden one. For an `UNKNOWN` node see "Leak safety" below. Empty (`""`) for a container node (a node with one or more children) — a container never re-emits a descendant's projected value across its own full span. |
| `children`     | array           | The direct children, each itself a node object with this same shape. Empty (`[]`) for a leaf node. |

## Leak safety

The JSON serializer is a pure structural walk of the already leak-proof `TraceNode` tree:
container nodes carry an empty `displayValue` by construction, and the serializer emits
`displayValue` verbatim, adding no new byte surface. A sensitive (e.g. `MASKED`) `DATA` leaf's
`displayValue` in the JSON is always its already-computed projection (for example `"****"`), never
the underlying raw bytes. An `UNKNOWN` node carries its `type: "UNKNOWN"`, `offset`, and `length` like
any other node, but no field identifier. Its bytes, not declared or not read, are shown as `*` per byte
(`[hidden]` inside a hidden field). A trace made with `UnknownBytes.SHOWN` shows them all as uppercase hex and
**can hold card data in clear**: it is for test environments, never for a production log. The JSON does not say
which mode made it.

## Determinism

For the same `TraceNode` input, `serialize(...)` returns byte-identical output across repeated
calls, threads, and runs: output is compact (no indentation), UTF-8, with the fixed field order
documented above.

## Out of scope for this schema (v2)

- `Trace`'s `isComplete()`/`failurePoint()` completeness metadata is NOT part of this JSON — the
  serializer receives only the trace **root node**, not the envelope. A future schema v3 could add an
  envelope-level completeness block; that would be a breaking change per the versioning policy above.
- ASCII-art rendering of a trace (a separate, human-readable export) is a different feature
  (`AsciiArtExporter`), out of scope for this JSON contract.

## Canonical example

The following is the canonical example referenced by this document's test coverage
(`TraceJsonSchemaDocTest`) — it is byte-for-byte identical to both the serializer's actual output for
the fixture tree described below and to the `golden-trace.json` test resource.

The fixture tree: a `STRUCTURE` root (offset 0, length 10) containing three children — a masked
`DATA` leaf (`fieldId "2"`, `displayValue "****"`, a sensitivity projection, never raw bytes); a
nested `STRUCTURE` graft (`fieldId "3"`) containing its own `DATA` leaf (`fieldId "1"`, hex
projection `"48656C6C"`); and an `UNKNOWN` node (`fieldId` absent, `displayValue "FFEE"` as with
`UnknownBytes.SHOWN`) carrying its byte range (`offset 8`, `length 2`).

```json
{"schemaVersion":2,"root":{"type":"STRUCTURE","fieldId":null,"occurrence":1,"name":null,"offset":0,"length":10,"valueOffset":0,"valueLength":10,"prefixes":[],"displayValue":"","children":[{"type":"DATA","fieldId":"2","occurrence":1,"name":null,"offset":0,"length":4,"valueOffset":0,"valueLength":4,"prefixes":[],"displayValue":"****","children":[]},{"type":"STRUCTURE","fieldId":"3","occurrence":1,"name":null,"offset":4,"length":4,"valueOffset":4,"valueLength":4,"prefixes":[],"displayValue":"","children":[{"type":"DATA","fieldId":"1","occurrence":1,"name":null,"offset":4,"length":4,"valueOffset":4,"valueLength":4,"prefixes":[],"displayValue":"48656C6C","children":[]}]},{"type":"UNKNOWN","fieldId":null,"occurrence":1,"name":null,"offset":8,"length":2,"valueOffset":8,"valueLength":2,"prefixes":[],"displayValue":"FFEE","children":[]}]}}
```

A node with a name and a prefix, here a masked field with a two-byte length in front of its 16 bytes
(checked by the same test):

```json
{"type":"DATA","fieldId":"2","occurrence":1,"name":"Primary account number","offset":0,"length":18,"valueOffset":2,"valueLength":16,"prefixes":[{"kind":"LENGTH","offset":0,"length":2}],"displayValue":"****************","children":[]}
```
