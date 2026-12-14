# R8 规则（lean / release 生效）
# Room、kotlinx.serialization、OkHttp、Compose 都自带 consumer rules，这里只补通用项。

# 保留行号，崩溃堆栈仍可定位（类名会被混淆，配 mapping.txt 还原）
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Jsoup 的 HTML 解析器按标签名反射实例化节点类
-keep class org.jsoup.nodes.** { *; }
-keep class org.jsoup.parser.** { *; }