#!/bin/sh

run_gradle() {
  ./gradlew "$@" || {
    status=$?
    printf 'BUILD FAILED! (./gradlew %s, exit %s)\n' "$*" "$status" >&2
    exit "$status"
  }
}

run_gradle clean

# 编译宿主
run_gradle :Samples:PluginMain:assembleF1Debug
# 宿主编译产物目录
host_dir=Samples/PluginMain/build/outputs/apk/f1/debug

# 编译并集成到宿主内置apk
for plugin in PluginTestBase PluginTest PluginTest2 PluginHelloWorld baidumapsdk wxsdklibrary; do
  # 遍历编译插件
  run_gradle ":Samples:$plugin:assembleF1Debug"
  # 插件编译产物
  plugin_apk="Samples/$plugin/build/outputs/apk/f1/debug/$plugin-f1-debug.apk"
  for host_apk in "$host_dir"/*.apk; do
    # 为每个 ABI 的宿主 APK 添加或替换当前插件并重签
    run_gradle :Samples:PluginMain:embedF1DebugFairyPlugins --host-apk="$host_apk" --plugin-apk="$plugin_apk"
  done
done

# 插件内置完成后将宿主APK重命名，以示区分
for host_apk in "$host_dir"/*.apk; do
  emmed_apk="${host_apk%.apk}-emmed.apk"
  mv "$host_apk" "$emmed_apk" || exit $?
  if [ -f "$host_apk.idsig" ]; then
    mv "$host_apk.idsig" "$emmed_apk.idsig" || exit $?
  fi
done
metadata="$host_dir/output-metadata.json"
sed 's/\("outputFile"[[:space:]]*:[[:space:]]*"[^"]*\)\.apk"/\1-emmed.apk"/' "$metadata" > "$metadata.tmp" || exit $?
mv "$metadata.tmp" "$metadata" || exit $?

# 检查目标设备的ABI平台，根据ABI平台选择对应的宿主APK，再安装到目标设备中
adb_command=adb
if [ -n "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" ]; then
  adb_command="${ANDROID_HOME:-${ANDROID_SDK_ROOT}}/platform-tools/adb"
fi
abi_list=$("$adb_command" shell getprop ro.product.cpu.abilist) || exit $?
apk=
for abi in $(printf '%s' "$abi_list" | tr ',\r' ' '); do
  candidate="$host_dir/PluginMain-f1-$abi-debug-emmed.apk"
  if [ -f "$candidate" ]; then
    apk=$candidate
    break
  fi
done
if [ -z "$apk" ]; then
  printf 'No derived host APK for device ABIs: %s\n' "$abi_list" >&2
  exit 1
fi
"$adb_command" install -r "$apk" || exit $?
printf 'ALL BUILD AND INSTALL SUCCESSFUL!\n'
