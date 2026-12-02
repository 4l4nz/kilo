# 交接：给内置食物库加英文

给负责 `food-lib/` 的 agent。Kilo 已经支持英文界面（「我的 → 语言」）。现在 1,088 条内置食物只有中文名，英文模式下食物名、份量和说明仍显示中文。

这次只补**英文数据**。营养数值、图片、key 和所有中文字段都不动，App 里的接入由 Kilo 开发 agent 负责。

## 1. 要交付什么

- `food-lib/data/categories/*.json` 的每条食物新增一个 `en` 对象（格式见 §2）。
- `build.py` 把 `en` 原样带进 `food-lib/foods.json`，并同步写一份到 App 资源（`APP_FOODS_PATH`）。`version` 加 1，`generated` 写当天日期。
- `validate.py` 加上 §4 的英文检查，零错误通过。`validation_report.txt` 更新。
- 一份抽查表 `food-lib/review/en_sample.md`，每个分类 5 条，共 80 条：中文名 → 英文名 / 份量 / 说明。

## 2. 格式

在每条食物上加 `en`，其他字段原样保留：

```json
{
  "key": "rice",
  "name": "米饭",
  "aliases": ["白米饭", "大米饭", "蒸米饭", "白饭"],
  "units": [{"label": "1 碗", "grams": 150}, {"label": "1 小碗", "grams": 100}, {"label": "1 大碗", "grams": 220}],
  "note": null,
  "en": {
    "name": "Steamed rice",
    "aliases": ["White rice", "Plain rice"],
    "units": ["1 bowl", "1 small bowl", "1 large bowl"],
    "note": null
  }
}
```

| 字段 | 要求 |
|---|---|
| `en.name` | 必填。句首大写，其余小写（专有名词除外），如 `Kung pao chicken`、`Mapo tofu`。不带品牌。括号里的做法照中文保留，如 `贝贝南瓜(蒸)` → `Kabocha squash (steamed)`，用半角括号。 |
| `en.aliases` | 0–4 个，可以为空数组。放英美不同叫法（`Eggplant` / `Aubergine`）、常见拼音菜名（`Jiaozi`）、更口语的说法。不要和 `en.name` 重复。 |
| `en.units` | 必填。**和 `units` 等长、同顺序**，只写英文标签，克数沿用中文那条。 |
| `en.note` | 中文 `note` 为 `null` 时也写 `null`。否则逐句翻译，事实不增不减（比如每份用油量、是否带皮），半角标点，不超过 100 个字符。 |

## 3. 命名规则

**菜名**
- 有通行英文名的用通行名：`Kung pao chicken`、`Mapo tofu`、`Char siu`、`Wonton soup`。
- 没有的按「做法 + 主料」直译：`番茄炒蛋` → `Stir-fried tomato and egg`，`红烧肉` → `Red-braised pork belly`。
- 地方小吃保留拼音并加简短说明：`肠粉` → `Cheung fun (rice noodle rolls)`。

**份量**（App 会把 `1 <单个词>` 自动扩展成 `½ <词>` 和 `2 <复数>`）
- 默认份量（第一条）尽量写成 `1 + 单个名词`：`1 bowl`、`1 slice`、`1 cup`、`1 egg`、`1 banana`。
- 「个」按食物选自然的名词（`1 bun`、`1 egg`、`1 apple`）；实在没有合适的才用 `1 piece`。
- `半个` → `½ bun`，`中杯` → `1 medium cup`，`1 份(2 片)` → `1 serving (2 slices)`。

**拼写**
- 用美式拼写（`yogurt`、`flavor`）。英式拼写可以放进别名。

## 4. 校验（加进 `validate.py`）

- 每条都有 `en`，`en.name` 非空，`en.units` 是字符串数组且长度等于 `units`。
- `en` 的任何字段不含中文字符（U+4E00–9FFF）和全角标点。
- `en.name` 全库唯一（忽略大小写）。`en.aliases` 不与任何一条的 `en.name` 或其他别名冲突，规则和中文别名一致。
- `en.note` 为 `null` 时，中文 `note` 也必须为 `null`；反之亦然。
- 中文字段、营养、图片、key 与上一版逐条比对，必须完全一致。脚本里加一个和上一版 `foods.json` 的对比检查。

## 5. 步骤

1. 先做抽查表里的 80 条，连同 `en_sample.md` 一起交给用户看命名风格。确认后再做全部。
2. 全部完成后跑 `python3 food-lib/scripts/build.py --date YYYY-MM-DD` 和 `python3 food-lib/scripts/validate.py`。
3. 在 `food-lib/README.md` 补一句英文字段的说明，在 `INTEGRATION.md` 的 schema 里加上 `en`。

## 6. 不要做

- 不改营养数值、图片、`key`、中文名、中文别名、拼音和分类。
- 不改 App 代码，也不动 `shared/` 下除 `foods.json` 以外的文件。
- 不新增或删除食物。
