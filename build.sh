#!/bin/sh

run_gradle() {
  ./gradlew "$@" || {
    status=$?
    printf 'BUILD FAILED! (./gradlew %s, exit %s)\n' "$*" "$status" >&2
    exit "$status"
  }
}

# 编译前需先打开 settings.gradle 中的 buildSamples 开关。
run_gradle clean
# 先导出宿主 BAR，供插件编译
run_gradle :Samples:PluginMain:assembleF1Debug
# 再编译基础插件
run_gradle :Samples:PluginTestBase:assembleF1Debug
# 再编译所有插件
run_gradle assembleF1Debug
# 重新打包宿主，把编译好的插件 APK 内置到宿主。
run_gradle :Samples:PluginMain:assembleF1Debug
# 安装宿主
run_gradle :Samples:PluginMain:installF1Debug
printf 'ALL BUILD SUCCESSFUL!\n'
