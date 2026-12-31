set -e
cd "$(dirname "$0")"; unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
G=$(ls /root/.gradle/caches/modules-2/files-2.1/com.google.code.gson/gson/2.10.1/*/gson-2.10.1.jar | head -1)
rm -rf out; mkdir -p out dist/launcher
R=../src/main/java/gg/dowcraft/apoc/rules
javac --release 21 -encoding UTF-8 -cp $G -d out src/apoc/Launcher.java src/apoc/CostEditor.java $R/WorldOption.java $R/MatchSettings.java
(cd out; unzip -qo $G 'com/*')
cp icon.png out/
printf 'Main-Class: apoc.Launcher\n' > m.txt
jar cfm dist/launcher/launcher.jar m.txt -C out .
echo '1 ICON "icon.ico"' > icon.rc
python3 -m ziglang cc -target x86_64-windows-gnu -municode -mwindows -O2 -s stub.c icon.rc -o "dist/DowCraft Apocalypse.exe"
python3 -m ziglang cc -target x86_64-windows-gnu -municode -mwindows -O2 -s -DCOSTS stub.c icon.rc -o "dist/Cost Editor.exe"
rm -f dist/*.pdb; ls -la dist dist/launcher
