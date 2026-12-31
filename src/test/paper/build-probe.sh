#!/usr/bin/env bash
# Build the test-only Paper probe plugin JARs for the UltiTrade legacy-data rows.
#
# The probe is not part of the module JAR and not part of `mvn test`: it is a Bukkit plugin loaded by
# a real server together with the shipped UltiTrade module, so it is compiled against the API of the
# server it will run on -- once for the old runtime (UltiTools-API 6.3.0 + Paper 1.21.11, JDK 21) that
# seeds the rows, once for the target runtime (UltiTools-API 7.15.0 + Paper 26.3, JDK 25) that reads
# them back. `probe-plugin.yml` becomes the JAR's own `plugin.yml`.
#
# The classpath comes from a throwaway POM that declares only those two artifacts, so neither the
# module's test dependencies (MockBukkit, the test kit) nor its own classes can leak into the probe:
# the probe must compile with what a server gives an ordinary plugin.
#
# Usage: bash src/test/paper/build-probe.sh <output-directory>
set -euo pipefail

out=$(realpath -m -- "${1:?Usage: build-probe.sh <output-directory> [old|new|both]}")
runtime=${2:-both}
if (( $# > 2 )) || [[ ! $runtime =~ ^(old|new|both)$ ]]; then
    echo 'Usage: build-probe.sh <output-directory> [old|new|both]' >&2
    exit 2
fi
repo=$(cd "$(dirname "$0")/../../.." && pwd)
mvn=${MVN:-$(command -v mvn)}
api_old=${API_OLD:-6.3.0}
api_new=${API_NEW:-7.15.0}
paper_old=${PAPER_OLD:-1.21.11-R0.1-SNAPSHOT}
paper_new=${PAPER_NEW:-26.3.build.258-stable}

write_probe_pom() { # <file> <api version> <paper version>
    cat >"$1" <<POM
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.ultikits.plugins</groupId>
  <artifactId>ultitrade-paper-probe-scaffold</artifactId>
  <version>1</version>
  <packaging>pom</packaging>
  <repositories>
    <repository><id>papermc</id><url>https://repo.papermc.io/repository/maven-public/</url></repository>
  </repositories>
  <dependencies>
    <dependency>
      <groupId>io.papermc.paper</groupId><artifactId>paper-api</artifactId><version>$3</version><scope>provided</scope>
    </dependency>
    <dependency>
      <groupId>com.ultikits</groupId><artifactId>UltiTools-API</artifactId><version>$2</version><scope>provided</scope>
    </dependency>
  </dependencies>
</project>
POM
}

build_probe() { # <name> <jdk home> <api version> <paper version>
    local name=$1 jdk=$2 api=$3 paper=$4 cp classes
    cp=$out/classpath-$name.txt
    write_probe_pom "$out/probe-scaffold-$name.pom" "$api" "$paper"
    "$mvn" -B -q -f "$out/probe-scaffold-$name.pom" dependency:build-classpath \
        -Dmdep.includeScope=provided -Dmdep.outputFile="$cp"
    classes=$out/classes-$name
    rm -rf "$classes"; mkdir -p "$classes"
    "$jdk/bin/javac" -nowarn -d "$classes" -cp "$(cat "$cp")" \
        "$repo"/src/test/paper/java/com/ultikits/plugins/trade/paper/*.java
    cp "$repo/src/test/resources/paper/probe-plugin.yml" "$classes/plugin.yml"
    ( cd "$classes" && "$jdk/bin/jar" --create --file "$out/UltiTradePaperProbe-$name.jar" . )
    echo "built $out/UltiTradePaperProbe-$name.jar (UltiTools-API $api, Paper $paper)"
}

mkdir -p "$out"
if [[ $runtime != new ]]; then
    build_probe old "${JAVA_HOME_21:?Set JAVA_HOME_21 to a JDK 21 home}" "$api_old" "$paper_old"
fi
if [[ $runtime != old ]]; then
    build_probe new "${JAVA_HOME_25:-${JAVA_HOME:?Set JAVA_HOME or JAVA_HOME_25 to a JDK 25 home}}" "$api_new" "$paper_new"
fi
