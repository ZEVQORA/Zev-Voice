#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cat > "$work/Compile.java" <<'JAVA'
import javax.tools.ToolProvider;
class Compile {
    public static void main(String[] args) { System.exit(ToolProvider.getSystemJavaCompiler().run(null,null,null,args)); }
}
JAVA
java "$work/Compile.java" -encoding UTF-8 -Xlint:-options -source 17 -target 17 -d "$work" app/src/main/java/com/zevqora/zevvoice/DraftFlow.java app/src/main/java/com/zevqora/zevvoice/MockProvider.java tests/DraftFlowTest.java
java -cp "$work" com.zevqora.zevvoice.DraftFlowTest
