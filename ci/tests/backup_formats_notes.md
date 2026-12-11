# External backup format findings

These notes describe the actual writable shape available to the current format adapters and importer.

## Hills

Hills stores an account's effective root in `serverUrl` and alternate roots in `serverRoutingList[].url`. The importer currently consumes route URLs but does not restore `selectedServerRoutingId`, so the exporter places the selected effective root in `serverUrl` and includes the primary root as an alternate whenever a line is selected. Each line root is serialized as a complete URL with its effective path. Hills' account `id` is numeric; exporting the list ordinal avoids collisions caused by mapping unrelated source IDs through Java `hashCode`.

## CapyPlayer

Capy stores its main endpoint as host/port/https/path and alternate roots in the stringified `backup_routes` JSON array. The importer restores `isUse` as the active line but does not preserve line path/reverse-proxy semantics as separate fields. The exporter therefore writes complete effective roots in the route host/path representation, and writes the selected effective root in the primary host/path fields. When a line is selected, the original main root is included in `backup_routes` so the root set survives import.

## Yamby

The supported Yamby envelope has one `BaseUrl` per server row. Its `configs` is an unrelated top-level array, and the current importer does not map it to server lines. There is no evidenced Yamby server-route field in the adapter contract. Consequently the current serializer can preserve the selected effective root through `BaseUrl`, but cannot preserve the set of main plus alternate roots without inventing unsupported data that Yamby may ignore or reject. The host contract treats `Yamby.alternate-route-root-set` as an explicit unsupported capability: it verifies that the selected effective root survives in `BaseUrl`, that no alternate lines are claimed after import, and emits an observation with `supported: false` and `alternate_roots_exported: false`. This keeps the suite green without representing the format limitation as successful route-set preservation. Supporting multiple roots needs a Yamby format sample/field contract and matching import mapping.
