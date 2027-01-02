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
src=app/src/main/java/com/zevqora/zevvoice
java "$work/Compile.java" -encoding UTF-8 -Xlint:-options -source 17 -target 17 -d "$work" \
    $src/DraftFlow.java $src/MockProvider.java $src/AsrClient.java $src/WebSocket.java $src/Usage.java $src/Minutes.java $src/Plans.java $src/Json.java $src/Wav.java $src/Speech.java $src/Voices.java $src/FileSpeech.java $src/Words.java $src/Snippets.java $src/Orders.java $src/Clips.java \
    app/src/site/java/com/zevqora/zevvoice/Channel.java $src/Account.java $src/Keys.java $src/Find.java $src/Translit.java $src/Sounds.java $src/Style.java $src/Glide.java $src/Lexicon.java $src/Sums.java $src/Typist.java \
    tests/DraftFlowTest.java tests/ApiTest.java tests/FileSpeechTest.java tests/TypingTest.java tests/VoicesTest.java tests/MinutesTest.java
java -cp "$work" com.zevqora.zevvoice.DraftFlowTest
java -cp "$work" com.zevqora.zevvoice.ApiTest
java -cp "$work" com.zevqora.zevvoice.FileSpeechTest
java -cp "$work" com.zevqora.zevvoice.TypingTest
java -cp "$work" com.zevqora.zevvoice.VoicesTest ../shared/voices.tsv
java -cp "$work" com.zevqora.zevvoice.MinutesTest ../shared/minutes.tsv
python3 tests/check_source.py
