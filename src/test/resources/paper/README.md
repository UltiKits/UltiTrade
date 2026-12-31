# Legacy data probe

The probe is a test-only Bukkit plugin. It must not be loaded on a live server or pointed at a live
database. It loads the shipped UltiTrade module, uses its item YAML codec and data operators, and
does not implement its own serializer or construct the stored YAML by hand.

## Seed on the old runtime

Use a separate clean server directory and storage destination for each backend. Install published
UltiTools-API `6.3.0` and Paper `1.21.11-132-c5eb079`, with UltiTrade `2.1.0` under
`plugins/UltiTools/plugins/`. Build the separate probe JARs (both runtimes, each against the Paper and
UltiTools API it will load under, from the repository alone) with
`bash src/test/paper/build-probe.sh <output-directory>`, which writes
`UltiTradePaperProbe-old.jar` for this section and `UltiTradePaperProbe-new.jar` for the read-back
section; put the one that matches the server under `plugins/`. The probe classpath is only Paper and
the framework API, so no test-only dependency can hide a missing server class. Configure the backend
in `plugins/UltiTools/config.yml` before startup, and create
`plugins/UltiTools/pluginConfig/UltiTrade/config/trade.yml` containing the line `enable-trade-log: false`.
The rows carry a fixed date (2026-09-21), and the log cleanup that starts one second after the module would
delete the trade-log row once it is older than `log-retention-days`; with the trade log off, no cleanup is
scheduled. `run-legacy-rows.sh` refuses to start without that line.
For MySQL, use an isolated database containing no existing UltiTrade tables.

With the EULA accepted and a loopback Paper port in `25901–25909`, run:

```sh
bash src/test/paper/run-legacy-rows.sh seed sqlite <isolated-server-directory> <paper-jar>
```

Repeat with `json` and `mysql`. Save each closed data set as emitted by the backend. For MySQL, retain
the schema as well as the inserted rows when dumping the database. Record the Paper build and data
version, the artifact hashes and the precise generation command with the fixtures. The probe seeds
regular, partial-remainder and `CLAIMED` records through the published module's codec and data layer.
This does not run a player's claim or represent a player save.

The committed synthetic fixtures were emitted by UltiTrade `2.1.0`, UltiTools-API `6.3.0`
and Paper `1.21.11-132-c5eb079` (Minecraft data version `4671`) using the `seed` command above:

| Fixture | Storage | SHA-256 |
|---|---|---|
| `legacy/sqliteDB/UltiTrade.db` | Closed SQLite database | `495a1c115bafbaf8ec6e24e9b2f9700cd3be003bec87e6a936eb183d74b147fe` |
| `legacy/json-data.tar.gz` | Tar of the original `data/UltiTrade` directory (its filenames include `:`) | `50c9d8ab7e2ec4fa2e0b64249ff60d82a6461364aefe08d977d26e4961e47a92` |
| `legacy/mysql.sql` | MySQL `8.0.46`, `mysqldump --no-tablespaces --skip-lock-tables --skip-comments`, final blank line removed | `f06b0a06f61db102a23bf1dee79e79a0a63c8e8812c32c6963207332c4aef3f3` |

Seed artifact SHA-256: UltiTrade `649ba67d401e3f32cf5e23d585fac8cb57759d2995aefacefb54705bd1a31677`;
UltiTools-API `9cff8236be3eb30f2d72c3f2dba606a4d604e411395a176533bba8d30d221217`;
Paper `5ffef465eeeb5f2a3c23a24419d97c51afd7dbb4923ff42df9a3f58bba1ccfba`.

## Read back on the target runtime

Stage an unmodified copy of the fixture in the same backend on a fresh Paper `26.3` build `258` server
with UltiTools-API `7.15.0`, the new packaged module, the separately packaged probe and the same
`enable-trade-log: false` line in `trade.yml`. Run the same
command with `verify` and that backend. The probe looks up records by primary key and recipient,
checks the preference and audit rows, and checks exact items, amounts, metadata and nested stacks
via the module's decoder. `verify mysql` also exercises a conditional update with stale/current
markers and checks that a rolled-back change is absent after the transaction. It verifies with JDBC
metadata that the MySQL fixture schema's `items` and `after_delivery` are both `longtext`.

The **Packaged module on real Paper** job runs the SQLite and JSON probes via
`src/test/paper/verify-file-fixtures.sh`. For MySQL, import `legacy/mysql.sql` into an empty,
isolated database before starting Paper and run `run-legacy-rows.sh verify mysql`; CI does not run that probe.

With `ULTITRADE_TEST_MYSQL_URL` set to a disposable server (for example
`jdbc:mysql://127.0.0.1:3306/?user=root`), `TradeOfflineReturnRestartTest` also runs against MySQL, in a database
it creates and drops. Both CI jobs start one. Without the variable the MySQL case is skipped, and with `CI=true` it
fails.
