# Kilo `food-lib` 接入与使用指南（供 App 开发 Agent）

本文面向负责将 `food-lib/` 接入 Kilo KMP（Android / iOS）客户端的开发 Agent，说明产物清单、JSON 契约、Room 迁移、资源打包、搜索与 AI 匹配规则及常见避坑点。

---

## 1. 哪些文件要进 App，哪些不要

| 路径 | 是否打进 App | 建议目标位置（参考 `exercises.json` 现有做法） | 体积 |
|---|:---:|---|---:|
| `food-lib/foods.json` | **是** | `shared/src/commonMain/composeResources/files/foods.json`（`build.py` 自动同步紧凑版） | ~1,145 KB（App 紧凑版 ~681 KB） |
| `food-lib/images/*.webp` | **是** | `shared/src/commonMain/composeResources/files/food_images/*.webp` | 7.18 MB（1,057 张） |
| `food-lib/credits.json` | **按需 / 精简后接入** | `files/food_credits.json` 或编译期/手工提炼的第三方许可声明（见 §7） | 1.11 MB（含完整 prompt） |
| `food-lib/sources.json` | **否** | 仅留仓库供数据审计，无需进包 | 593 KB |
| `food-lib/data/`、`scripts/` | **否** | 仅离线构建工具链使用 | — |
| `food-lib/raw/`、`review/` | **严禁进包** | 已 gitignore 的原始数据、1K 原图与审图网格 | 数百 MB |

> **注意**：`composeResources/files/photos/` 已被训练动作库占用，食物图片请放独立目录（如 `files/food_images/`），避免文件名冲突。

---

## 2. `foods.json` Schema 与字段语义

顶层结构：

```json
{
  "version": 3,
  "generated": "2026-12-01",
  "foods": [ /* 1,088 items */ ]
}
```

单条记录结构：

```json
{
  "key": "beibei_pumpkin",
  "name": "贝贝南瓜(蒸)",
  "aliases": ["贝贝南瓜", "板栗南瓜", "小南瓜(蒸)", "栗面南瓜"],
  "pinyin": "beibeinangua",
  "initials": "bbng",
  "category": "staple",
  "liquid": false,
  "per100": {
    "kcal": 73,
    "protein": 1.6,
    "carbs": 18.9,
    "fat": 0.2,
    "fiber": 3.2,
    "sugar": 3.5,
    "sodium": 6,
    "alcohol": null
  },
  "units": [
    { "label": "半个", "grams": 150 },
    { "label": "1 个", "grams": 300 }
  ],
  "popularity": 5,
  "image": "beibei_pumpkin.webp",
  "note": "仅计去籽可食果肉，粉糯热量明显高于普通南瓜",
  "en": {
    "name": "Kabocha squash (steamed)",
    "aliases": ["Kabocha", "Japanese pumpkin", "Beibei pumpkin"],
    "units": ["½ squash", "1 squash"],
    "note": "Seeded edible flesh only; starchier and higher in calories than regular pumpkin"
  }
}
```

### 字段契约与不变量（均经 `validate.py` 强校验）

| 字段 | 类型 | 约束与使用注意 |
|---|---|---|
| `version` | `Int` | 当前为 `3`（v2 新增全量食物库，v3 为全部 1,088 条补齐 `en` 英文字段，营养与中文字段零改动） |
| `key` | `String` | 全局唯一，仅含 `[a-z0-9_]`；**100% 包含原 `BuiltinFoods.kt` 全部 64 个 key** |
| `name` | `String` | 全局唯一，半角括号 `(...)` 标示生熟/加工形态，无全角括号、无品牌名 |
| `aliases` | `List<String>` | 全局唯一，且**不与任何条目的 `name` 冲突**；高频不带括号基本名（如 `鸡蛋`、`鸡胸肉`、`酸奶`、`花生`、`猪排骨`、`牛腩`）已放入最常见形态的 `aliases` |
| `pinyin` | `String` | 仅含小写 ASCII 字母（不含空格与括号说明），如 `fanqiechaodan` |
| `initials` | `String` | 对应 `pinyin` 各字首字母，如 `fqcd` |
| `category` | `String` | 固定 16 个 key（见 §3），`foods.json` 已按「分类顺序 → `popularity` 降序 → `key` 升序」预排序 |
| `liquid` | `Boolean` | `true` 时 `per100` 为每 100 ml，`units[].grams` 实为毫升数（UI 单位显示 `ml` 而非 `g`） |
| `per100.kcal` | `Int` | 0–900；整数千卡 |
| `per100.protein/carbs/fat` | `Double` | 1 位小数，单位 g；`protein + carbs + fat + (alcohol ?: 0) <= 100` |
| `per100.fiber/sugar/sodium/alcohol` | `Double?` / `Int?` | **可为 `null`**！`null` 表示该字段未测/不适用，**切勿强转显示为 `0`**；`sodium` 单位为 **mg**（整数）；`fiber`/`sugar` 均已包含在 `carbs` 内且 `<= carbs` |
| `units` | `List<{label, grams}>` | 1–3 个常用份量，`units[0]` 为默认首选份量；`grams > 0`；同条目所有份量与 `per100` 保持一致口径（不会混用含汤与净肉） |
| `popularity` | `Int` | 1–5（5 最高频），搜索同匹配度下按 `popularity DESC` 排序 |
| `image` | `String` | 文件名 `<stem>.webp`；**有 31 条变体共用主图**（例如 `milk_skim` 使用 `milk.webp`），**务必读 `food.image`，严禁自行拼 `"${food.key}.webp"`** |
| `note` | `String?` | 面向用户的简短说明（生熟、去皮/去骨、用油前提等，已校验不含内部技术术语），可直接展示在食物详情页 |
| `en.name` | `String` | 必填，全库唯一（忽略大小写），美式拼写、句首大写（专有名词除外）、半角括号、无品牌名、无中文与全角标点 |
| `en.aliases` | `List<String>` | 0–4 个（可为空数组），全局唯一（忽略大小写）且不与任何条目的 `en.name` 冲突 |
| `en.units` | `List<String>` | 必填，**与 `units` 严格等长、同顺序**，克数直接沿用对应 `units[i].grams`；默认第 1 项兼容 `FoodDialogs.portionChoices()` 的 `1 <word>` 自动扩展规则（无不规则复数拼写错误），半份统一用 Unicode `½` |
| `en.note` | `String?` | 与中文 `note` 严格同为 `null` 或非空；非空时为忠实直译、纯 ASCII 标点、不超过 100 字符 |

---

## 3. 16 个固定分类 key 与建议中文展示名

按 `foods.json` 内置顺序（同 `docs/handoff/food-library.md` §3.6）：

| 顺序 | `category` key | 中文名 | 条数 |
|---:|---|---|---:|
| 1 | `staple` | 主食 | 99 |
| 2 | `pastry` | 面点早点 | 70 |
| 3 | `meat` | 畜禽肉 | 90 |
| 4 | `seafood` | 水产 | 50 |
| 5 | `egg_dairy` | 蛋奶 | 45 |
| 6 | `soy` | 豆制品 | 35 |
| 7 | `vegetable` | 蔬菜菌藻 | 121 |
| 8 | `fruit` | 水果 | 75 |
| 9 | `nut` | 坚果种子 | 30 |
| 10 | `dish` | 家常菜 | 206 |
| 11 | `soup` | 汤羹 | 30 |
| 12 | `takeout` | 快餐盖饭 | 82 |
| 13 | `snack` | 零食甜点 | 50 |
| 14 | `drink` | 饮品 | 60 |
| 15 | `condiment` | 油脂调味 | 30 |
| 16 | `supplement` | 健身补剂 | 15 |

---

## 4. 数据库迁移与 Seed 接入要点（Room）

参考现有 `ExerciseRepository.ensureSeeded()`（读取 `Res.readBytes("files/exercises.json")` + `Mutex` + `SettingEntity` 版本号）与 `FoodRepository.ensureSeeded()`：

1. **扩展 `FoodEntity` 与 Room Migration**：
   - 新增列（均提供默认值或可空，保证 `BackupService` 旧备份反序列化兼容）：
     - `initials: String? = null`（原 `pinyin` 列此前存的是首字母，迁移后改为存全拼 `pinyin`，首字母存 `initials`）
     - `aliases: String = ""`（建议用 `\n` 或 JSON 数组存储；如需 SQL 精确匹配别名且避免 `LIKE` 误伤，推荐建独立索引表 `food_alias(foodId, alias)`）
     - `category: String = "dish"`（建议建索引 `Index("category")`）
     - `popularity: Int = 3`
     - `image: String? = null`（用户自建 `CUSTOM` 食物为 `null`）
     - `note: String? = null`
     - `unitsJson: String? = null`（序列化保存全部 1–3 个 `units`；同时继续把 `units[0]` 同步写入现有 `unitLabel` / `unitGrams`，保持旧代码与导出兼容）
     - `fiberPer100: Double? = null`、`sugarPer100: Double? = null`、`sodiumMgPer100: Double? = null`、`alcoholPer100: Double? = null`
2. **保留老用户 `FoodEntryEntity.foodId` 稳定**：
   - `ensureSeeded()` 必须继续按 `builtinKey` 对齐已有行的 `id`（`existing[seed.key]?.id ?: 0`），因为 64 个旧 `BuiltinFoods.kt` key 全部保留且语义一致，老用户历史饮食记录的 `foodId` 不会失效。
   - 使用 `foods.json` 顶层的 `version`（`2`）对比 `settings.get("food.seedVersion")`，分批（如 `chunked(500)`）在事务中 `upsertAll`，最后再写版本号；并像 `ExerciseRepository` 一样加 `Mutex` 防并发重复 seed。
   - **不要删除** `source = CUSTOM` 的用户自建食物。

---

## 5. 搜索与 AI 识别匹配规则

### 5.1 食物搜索（`FoodRepository.search`）

- 查询归一化：`trim().lowercase().replace('（', '(').replace('）', ')')`。
- **SQL `LIKE` 通配符转义**：库内含 `%`（如 `黑巧克力(70%)`、`牛奶(全脂)` 等）或用户输入含 `%` / `_` / `\` 时，若使用 SQL `LIKE`，**必须先转义 `\`, `%`, `_` 并附带 `ESCAPE '\'`**，避免通配符误匹配。
- 同时匹配 `name`、`aliases`、`pinyin`、`initials`（注意 `pinyin` / `initials` 是纯小写字母，中英文混搜可按需切分）。
- 推荐排序优先级：
  1. `name` 完全相等
  2. `aliases` 中某条完全相等
  3. `name` / `aliases` / `pinyin` / `initials` 前缀匹配
  4. 子串包含匹配
  5. 同级别内按 `popularity DESC`，再按 `source == CUSTOM` 优先或 `name ASC`。
- 分类浏览：按 `category` 过滤后直接按 `popularity DESC, key ASC` 展示。

### 5.2 AI 识别结果匹配（`FoodRepository.findForMatch` / `FoodAi.toDrafts`）

严格遵循 `docs/ai-pipeline.md` §3.6 与 `docs/handoff/food-library.md` §9 的顺序：

1. 先对模型返回的名称归一化：`trim().replace('（', '(').replace('）', ')')`。
2. **用户自建 (`CUSTOM`) 优先规则**：保留原有「同优先级下用户自建食物优先于内置库」的习惯。
3. **三段匹配顺序**：
   - **第 1 步（名称精确匹配）**：`food.name == normalized`（例如 `"黄焖鸡"` 命中纯菜 `huangmenji_dish`，`"黄焖鸡米饭"` 命中盖饭 `huangmenji`）。
   - **第 2 步（别名精确匹配）**：`normalized` 精确命中 `food.aliases` 中某一项（因为本库保证全局 `aliases` 唯一且已放入最常用不带括号基本名，如模型输出 `"鸡蛋"` 精确命中 `egg`、`"鸡胸肉"`/`"鸡胸脯肉"` 命中 `chicken_breast`、`"猪排骨"` 命中 `pork_ribs_cooked`、`"鸡小腿"`/`"琵琶腿"` 命中 `chicken_drumstick_cooked`）。
   - **第 3 步（基本名前缀兜底）**：使用转义后的 `food.name LIKE "$escaped(%" ESCAPE '\'`（或在内存中 `food.name.startsWith("$normalized(")`），如存在多个形态，按 `popularity DESC, key ASC` 取最高频条目（例如 `"麻辣烫"` 命中 `malatang_sesame`，`"烧卖"` 命中 `shaomai_pork`）。
4. 命中后：用库内 `per100` × AI 估算 `grams` 重算营养，并可附带 `food.image` 在确认页展示缩略图。

---

## 6. 图片加载与 UI 展示

- **路径**：通过 `food.image` 映射到 `files/food_images/${food.image}`（`320×320` 1:1 WebP）。
- **视觉特征**：全库 1,057 张统一为 `#F5F4F0` 浅暖灰底、主体居中约 70% 留白；在列表缩略图（如 48–64 dp 圆角方形）和确认页卡片中直接使用 `ContentScale.Crop` 或 `Fit` 均无裁切风险。
- **自定义食物兜底**：`food.image == null` 时展示统一的分类图标或浅灰占位图。
- **内存与解码**：单张仅 1.5–14.5 KB、`320×320`，建议配小型 LRU 内存缓存避免滚动列表重复从 `composeResources` 读字节。

---

## 7. 第三方许可与数据声明页（基于 `credits.json`）

App 需在「设置 → 关于 / 第三方许可」中展示食物库的数据与图片归属：

1. **营养数据来源**：
   - USDA FoodData Central（Foundation Foods `2026-10-29`、SR Legacy `2018-04`、Survey Foods FNDDS `2024-10-31`），公有领域（Public Domain），`https://fdc.nal.usda.gov/`。
   - 中式家常菜、面点、汤羹与快餐盖饭由上述公有领域原料数据结合公开标准配方计算得出。
2. **食物图片归属**（汇总自 `food-lib/credits.json`）：
   - 全库 1,057 张独立食物图片均为 `origin: "generated"`（AI 生成，无 CC BY-SA 实拍照片）：
     - Google Gemini (`models/gemini-nano-banana-2.1` via Gemini Batch API / Gemini API / Google AI Studio)：1,055 张
     - Antigravity image-generator (Google Gemini image generation)：2 张
   - 服务条款链接：`https://ai.google.dev/gemini-api/terms`。
   - 若许可页不需逐条展示 1,057 条英文 prompt，可直接在许可页展示上述聚合归属声明，或保留精简版清单以减小安装包 ~1.1 MB。

---

## 8. 接入验收检查清单

- [ ] 全新安装冷启动：`ensureSeeded()` 正常导入 1,088 条内置食物，无主线程阻塞。
- [ ] 老版本（`BuiltinFoods.VERSION = 1`）升级覆盖：原 64 条食物 `id` 保持不变，既有饮食记录的 `foodId` 关联与统计正常。
- [ ] 搜索验证：中文名、别名（如搜「西红柿」出「番茄」、搜「重庆小面」或 `cqxm` 出「重庆小面」、搜 `70%` 无 LIKE 通配符误伤）、全拼、首字母、分类筛选均正常。
- [ ] AI 识别匹配验证：输入「鸡蛋」「鸡胸肉」「鸡胸脯肉」「黄焖鸡」「黄焖鸡米饭」「兰州牛肉面」「麻辣烫」「酸奶」「红烧肉」「番茄炒蛋」「鸡小腿」均能命中预期高 popularity 默认形态。
- [ ] 液体与可选字段展示：`liquid == true` 显示 `ml`；`fiber`/`sugar`/`sodium`/`alcohol` 为 `null` 时不误显示 `0`。
- [ ] 图片验证：列表与确认页正确显示 `320×320` WebP，31 条共用图条目（如 `milk_skim`、`cola_zero`、`latte_oat`）正常加载不裂图；`iced_americano` 与 `huangmenji_dish` 显示独立图片。
- [ ] 包体积核对：确认 `raw/` 与 `review/` 未打入 APK / IPA。
