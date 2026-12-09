# 编码识别实测记录

对应任务 2.6，实现在 `domain/encoding/EncodingDetector.kt`，策略见 `design.md` D3。

## 策略回顾

1. BOM 存在即采信（UTF-8 / UTF-16LE / UTF-16BE），置信度 HIGH。
2. 否则对**固定候选集**逐个试解码 64KB 样本打分：
   `score = 汉字占比 − 2×替换字符占比 − 1×控制字符占比 + 严格解码奖励 0.05 − 丢失换行惩罚 0.5`
3. 分数相同按偏好排序：UTF-8 > UTF-8(BOM) > GBK > GB18030 > UTF-16LE > UTF-16BE。
4. 低置信条件（任一满足）：样本 < 256 字节、最高分 < 0.60、最高分与次高分差 < 0.05 且偏好顺序不站在最高分一边。
5. 纯 ASCII（所有字节 < 0x80）直接判 UTF-8 + HIGH —— 否则 UTF-16 会把 "Ch" 这类双字节读成汉字而拿到虚高分。

## 真实语料验证（Project Gutenberg 公版书）

样本：`app/src/test/resources/samples/real-*.txt`，取自《西遊記》（2.2MB）、《三國志演義》（1.8MB）、《豆棚閒話》（285KB），各截取前约 300KB（行边界），再去掉 Gutenberg 头尾。

| 样本 | 期望 | 实际 | 置信 | 前三名分数 |
|---|---|---|---|---|
| 西遊記 utf8 | UTF8 | UTF8 | HIGH | UTF8 0.745 / GB18030 0.640 |
| 西遊記 utf16le | UTF16LE | UTF16LE | HIGH | 由 BOM 直接采信 |
| 西遊記 gbk | GBK | GBK | HIGH | GBK 0.801 / GB18030 0.801 |
| 西遊記 gb18030 | GBK | GBK | HIGH | 同上（GBK 与 GB18030 字节一致） |
| 三國志演義 utf8 | UTF8 | UTF8 | HIGH | UTF8 0.749 / GB18030 0.651 |
| 三國志演義 utf16le | UTF16LE | UTF16LE | HIGH | BOM |
| 三國志演義 gbk | GBK | GBK | HIGH | GBK 0.752 |
| 豆棚閒話 utf8 | UTF8 | UTF8 | HIGH | UTF8 0.810 / GB18030 0.667 |
| 豆棚閒話 utf16le | UTF16LE | UTF16LE | HIGH | BOM |
| 豆棚閒話 gbk | GBK | GBK | HIGH | GBK 0.860 |

结论：**10/10 命中，全部 HIGH**。三本书都是繁体，说明候选打分不依赖简体分布。

## 合成边界样本

| 样本 | 结果 | 说明 |
|---|---|---|
| 纯 ASCII | UTF8 / HIGH | 所有 ASCII 兼容编码解码一致，UTF-16 是陷阱，已单独短路 |
| 拉丁字母 + 重音（latin-1） | 任意 / **LOW** | 无汉字，交用户手动选择 |
| < 256 字节 | **LOW** | 样本太短，任何判断都不值得采信 |
| GB18030 四字节区字符 | GB18030 胜出 | GBK 解码出现替换字符被扣分（见 `gb18030.txt` 样本） |

## 已知边界

- **GBK 与 GB18030 不可区分**：对 GBK 能表示的文本，两者解码结果逐字节一致。系统返回 GBK（更常见），二者可互换解码，不影响正确性。
- **Big5 不在候选集**：繁体 Big5 文本会被判成 GBK 并显示乱码，但置信度会是 LOW（替换字符多），用户可在预览页手动切换到 …—— 注意：`TextEncoding` 目前没有 Big5 项，接入它需要新增枚举值 + 一份 Big5 样本。
- **无 BOM 的 UTF-16 检测依赖换行信号**：把 UTF-8/GBK 误读成 UTF-16 会让换行字节变成多字节字符的一部分，用「字节里有 0x0A 但解码结果没有换行」判罚 0.5 分，实测把 UTF-16 假阳性的分数从 0.9 压到 0.4 以下。

## 复现方式

```bash
./gradlew testDebugUnitTest --tests '*EncodingDetectorTest*' --tests '*RealWorldEncodingTest*' -i
```

测试会打印每份样本的候选分数（`REAL_ENCODING ...`），可直接用来核对上表。
