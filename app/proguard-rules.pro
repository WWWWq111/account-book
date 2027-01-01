# 项目特定的 ProGuard/R8 规则（release 已开启 minify + shrinkResources，见 build.gradle.kts）
# Room 与 DataStore 的混淆规则已由依赖自带（AAR 内 proguard.txt），本项目代码无反射/序列化，无需额外 keep