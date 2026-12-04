# HyperPortal v0.2.0-ai17

## 文本分词面板：柔光玻璃重做

### 修掉的真 bug：词格挤压

`BoomWordsLayout.measureChip()` 用 `max(minWidth, baseWidth + measureText)` 算词格宽度，
而词格背景的左右 padding 是 `11+11=22dp`：

| | 渲染需要 | 旧基准 | 差 |
|---|---|---|---|
| 文字词格 | 文字 + 22dp | `word_base_width=18dp` | **窄 4dp** |
| 标点词格 | 文字 + 14dp | `punc_base_width=8dp` | **窄 6dp** |

每个词格都比测量值宽、比可用宽度窄，所以整排被压在一起。

新值把**宽度基准设为等于左右 padding 之和**（`12+12=24dp`），测量与渲染完全相等。
另外 `generateLayout()` 现在把行内间距 `chip_column_gap=7dp` 计入累计宽度，
`BoomChipPage` 给每个词格加 `marginEnd=7dp`，行间距由 `chip_row_padding_top=4dp`
上下各一份合计 8dp。

### 词格：从椭圆胶囊改成柔光玻璃圆角矩形

- 圆角 `18dp → 9dp`，高度固定 `33dp`
- 内外 padding `11/6 → 12/7`
- 底色三段 `#F0FFFFFF → #DCFCFDFF → #CDEDF5FF`，描边 `0.8dp #EEFFFFFF`
- 选中态 `#7EB8FF → #4A92F4 → #367AE4` + 顶部 8dp 内高光
- 标点词格与文字词格使用完全相同的形状参数

### 面板：补上缺失的玻璃层次

旧版只有一层 `0xE0FFFFFF` 渐变 + 一条内高光，在任何背景上都是"牛奶塑料"。新版：

- 染色降到 `132/108/118/138` alpha，让 `LocalWindowBlurBackdrop`(64dp) 的真实模糊透上来
- 新增**左上暖色渗光** `#38FFE2C4`、**右下冷色反光** `#4DBCD6FF`，玻璃有了厚度
- 新增**左上→右下斜向高光** `#96FFFFFF`，这是"玻璃"最核心的一笔
- 新增**磨砂颗粒**（64×64 噪声位图平铺，强度 0.10），消除塑料感
- 描边 `1dp → 1.5dp` 纯白，顶部内高光 `1.5dp → 1.2dp`(alpha 0.96)，
  底部内阴影改为 `#7896BE` alpha 0.18
- `FloatingPanel` 新增 `borderWidth / warmGlowColor / coolGlowColor / sheenColor / grainAlpha`
  等参数，默认值保持旧行为，其他面板不受影响
