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
in `plugins/UltiTools/config.yml` before startup.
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

## Read back on the target runtime

Stage an unmodified copy of the fixture in the same backend on a fresh Paper `26.3` build `258` server
with UltiTools-API `7.1.0`, the new packaged module and the separately packaged probe. Run the same
command with `verify` and that backend. The probe looks up records by primary key and recipient,
checks the preference and audit rows, and checks exact items, amounts, metadata and nested stacks
via the module's decoder. `verify mysql` also exercises a conditional update with stale/current
markers and checks that a rolled-back change is absent after the transaction. It verifies with JDBC
metadata that the MySQL fixture schema's `items` and `after_delivery` are both `longtext`.
