#!/usr/bin/env bash
set -euo pipefail

VERSION="${1:-v0.6.0}"
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIST_DIR="$ROOT_DIR/dist"
PKG_DIR="$DIST_DIR/Tsl-FSD-VisionLab-PC-Studio-$VERSION"
APK_OUT="$DIST_DIR/Tsl-FSD-VisionLab-Android-$VERSION-debug.apk"
ZIP_OUT="$DIST_DIR/Tsl-FSD-VisionLab-PC-Studio-$VERSION.zip"

echo "=================================================="
echo " Tsl-FSD-VisionLab 全平台编译与打包 ($VERSION)"
echo "=================================================="

rm -rf "$DIST_DIR"
mkdir -p "$DIST_DIR"

# 1. 编译并测试跨平台 C++17 核心 vision-core
echo "[1/3] 编译并测试 vision-core (C++17)..."
cmake -S "$ROOT_DIR/vision-core" -B "$ROOT_DIR/vision-core/build"
cmake --build "$ROOT_DIR/vision-core/build"
ctest --test-dir "$ROOT_DIR/vision-core/build" --output-on-failure

# 2. 编译并测试 Android APK
echo "[2/3] 编译并测试 Android 客户端 (APK)..."
if [[ -z "${JAVA_HOME:-}" ]]; then
  if [[ -d "/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home" ]]; then
    export JAVA_HOME="/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home"
  elif command -v /usr/libexec/java_home >/dev/null 2>&1; then
    export JAVA_HOME="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
  fi
fi

pushd "$ROOT_DIR/android-app" >/dev/null
./gradlew testDebugUnitTest assembleDebug --console=plain
cp "app/build/outputs/apk/debug/app-debug.apk" "$APK_OUT"
popd >/dev/null

# 3. 组装 PC 端便携版（保留 tools/ 与 datasets/ 相对路径结构）
echo "[3/3] 组装 PC 标注工作台与数据集工具便携包..."
mkdir -p "$PKG_DIR/tools" "$PKG_DIR/datasets" "$PKG_DIR/bin"
cp -R "$ROOT_DIR/tools/pc_studio" "$PKG_DIR/tools/"
cp -R "$ROOT_DIR/tools/dataset_hub" "$PKG_DIR/tools/"
cp -R "$ROOT_DIR/tools/dl_studio" "$PKG_DIR/tools/"
cp -R "$ROOT_DIR/tools/replay_eval" "$PKG_DIR/tools/"
cp -R "$ROOT_DIR/datasets/catalog" "$PKG_DIR/datasets/"
cp -R "$ROOT_DIR/datasets/samples" "$PKG_DIR/datasets/"
rm -rf "$PKG_DIR"/tools/*/__pycache__ "$PKG_DIR"/tools/pc_studio/published

if [[ -x "$ROOT_DIR/vision-core/build/vision_core_tests" ]]; then
  cp "$ROOT_DIR/vision-core/build/vision_core_tests" "$PKG_DIR/bin/"
fi

cat > "$PKG_DIR/启动PC标注工作台_macOS.command" <<'EOF'
#!/usr/bin/env bash
cd "$(dirname "$0")"
echo "正在启动 Tsl-FSD-VisionLab PC 标注工作台..."
(sleep 1.2 && open "http://127.0.0.1:8765") &
python3 tools/pc_studio/server.py
EOF
chmod +x "$PKG_DIR/启动PC标注工作台_macOS.command"

cat > "$PKG_DIR/start_pc_studio_linux.sh" <<'EOF'
#!/usr/bin/env bash
cd "$(dirname "$0")"
echo "Starting Tsl-FSD-VisionLab PC Studio..."
(sleep 1.2 && xdg-open "http://127.0.0.1:8765" >/dev/null 2>&1 || true) &
python3 tools/pc_studio/server.py
EOF
chmod +x "$PKG_DIR/start_pc_studio_linux.sh"

cat > "$PKG_DIR/启动PC标注工作台_Windows.bat" <<'EOF'
@echo off
cd /d "%~dp0"
echo 正在启动 Tsl-FSD-VisionLab PC 标注工作台...
start "" cmd /c "timeout /t 2 /nobreak >nul & start http://127.0.0.1:8765"
python tools\pc_studio\server.py
pause
EOF

cat > "$PKG_DIR/使用说明_PC版.txt" <<'EOF'
Tsl-FSD-VisionLab PC 标注工作台与数据集工具便携包

1. 环境要求：本机已安装 Python 3（无需额外第三方依赖即可启动标注工作台）。
2. 启动方式：
   - macOS：双击「启动PC标注工作台_macOS.command」
   - Windows：双击「启动PC标注工作台_Windows.bat」
   - Linux：运行 ./start_pc_studio_linux.sh
3. 启动后会自动打开 http://127.0.0.1:8765：
   - 导入视频 -> 快捷键打标 (A=左转, D=右转, W=直行, S=不提示)
   - 点击「发布到局域网供手机扫码」生成二维码
   - 在手机 App「标注 -> 扫码导入 (PC)」扫码或自动发现，即可将标注直接写入手机！
4. 如需使用 YOLO11n 自动预标注（auto_prelabel.py），请先执行：
   pip install -r tools/dataset_hub/requirements.txt
EOF

pushd "$DIST_DIR" >/dev/null
zip -rq "$(basename "$ZIP_OUT")" "$(basename "$PKG_DIR")"
popd >/dev/null

echo ""
echo "打包完成！产物列表："
ls -lh "$APK_OUT" "$ZIP_OUT"
shasum -a 256 "$APK_OUT" "$ZIP_OUT"
