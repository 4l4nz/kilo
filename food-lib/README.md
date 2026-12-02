# Kilo 默认食物库 (`food-lib/`)

> 状态：**全量交付 + 两轮审校修复 + 全量英文数据（v3）完成**（1,088 条中英双语食物、1,057 张独立 `320×320` 无元数据 WebP 图片、0 校验错误）。
> 交付目录严格位于 `food-lib/`（对应 `docs/handoff/food-library.md` 与 `docs/handoff/food-library-en.md` 产物规范）。

> **已接入 App(2026-11-30)**:图片已移到 `shared/src/commonMain/composeResources/files/food_images/`,只保留这一份,各脚本的图片目录都指向那里。`build.py` 除了写 `food-lib/foods.json`,还会输出一份压缩后的 `files/foods.json` 给 App 打包。改完数据重新跑 `build.py`,App 下次启动时会按 `version` 和 `generated` 自动同步。下文「`food-lib/images/`」都指这个新位置。

> **英文数据说明（v3，2026-12-01）**：全部 1,088 条食物均已在 `data/categories/*.json` 与 `foods.json` 中补齐 `en` 对象（`en.name`、`en.aliases`、`en.units`、`en.note`，美式拼写、句首大写、半角括号、与 `FoodDialogs.kt` 英文份量扩展兼容）；营养数值、图片、`key` 与所有中文字段经 `validate.py` 逐条比对与 v2 完全一致。

---

## 1. 交付产物一览

| 路径 | 说明 |
|---|---|
| `food-lib/foods.json` | 最终中英双语食物数据（`version: 3`，1,088 条含 `en` 字段，1,145.1 KB；同步输出 App 紧凑副本 `shared/.../files/foods.json` 680.7 KB） |
| `food-lib/sources.json` | 1,088 条数据来源、USDA `fdc_id`、菜谱原料配方、出品率及估算依据（592.7 KB） |
| `food-lib/credits.json` | 1,057 张独立图片的完整生成工具、模型名、完整 prompt 与条款链接（1.11 MB） |
| `food-lib/images/*.webp` | 1,057 张 `320×320` sRGB 无元数据 WebP，总大小 **7.18 MB**（上限 20 MB） |
| `food-lib/validation_report.txt` | `scripts/validate.py` 全量校验报告（**PASS — 0 errors, 68 warnings**，含全部英文校验与 v2 不变性比对） |
| `food-lib/INTEGRATION.md` | 面向 App 开发 Agent 的完整接入与使用指南（含 `en` Schema 契约） |
| `food-lib/review/en_sample.md` | 16 分类 × 5 条共 80 条英文命名/份量/说明抽查对照表（已 gitignore，本地保留） |
| `food-lib/review/*.png` | 16 个按分类生成的审图网格（已 gitignore，本地保留供人工抽查） |
| `food-lib/data/` | 可维护的 16 个分类源 JSON（`categories/*.json`）、离线拼音表（`pinyin_table.json`）与图片生成清单（`image_manifest.json`） |
| `food-lib/scripts/` | 全套可复现构建、拼音同步、图片处理、API/Batch 生图、审图与校验脚本及 `requirements.txt` |

---

## 2. 如何重新构建

### 2.1 环境依赖

仅需 Python 3.10+ 与 `Pillow`（标准库完成其余全部工作）：

```bash
pip install -r food-lib/scripts/requirements.txt
```

### 2.2 原始数据下载（USDA FoodData Central，公有领域）

所有外部原始数据均为美国农业部 USDA FoodData Central 公有领域 JSON 数据集（下载日期：`2026-11-26`，解压存放于已 gitignore 的 `food-lib/raw/usda/`）：

| 数据集 | 版本 / 发布日期 | 下载地址 | 条目数 |
|---|---|---|---:|
| Foundation Foods | `2026-10-29` | `https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_foundation_food_json_2026-10-29.zip` | 424 |
| SR Legacy | `2018-04` | `https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_sr_legacy_food_json_2018-04.zip` | 7,793 |
| Survey Foods (FNDDS) | `2024-10-31` | `https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_survey_food_json_2024-10-31.zip` | 5,432 |

合规声明：未拷贝《中国食物成分表》数值（有正式出版版权，非公有领域），未抓取商业 App 食物库，未使用 ODbL 协议的 Open Food Facts。

### 2.3 重建与校验命令

```bash
# 1. 构建本地 USDA SQLite 索引（13,649 条）
python3 food-lib/scripts/index_usda.py build

# 2. （如增删新中文条目）同步离线汉字拼音表
python3 food-lib/scripts/sync_pinyin.py

# 3. 确定性构建 foods.json（含 en 英文字段 + App 紧凑副本）与 sources.json
python3 food-lib/scripts/build.py --date YYYY-MM-DD

# 4. （可选）通过 Gemini API Standard / Batch 生成缺失图片
#    Standard: python3 food-lib/scripts/gen_images_api.py --mode standard --workers 6
#    Batch(半价): python3 food-lib/scripts/gen_images_api.py --mode batch --chunk-size 140 --wait

# 5. 将 raw/generated/ 原图统一处理为 320×320 无元数据 sRGB WebP（≤40 KB）
python3 food-lib/scripts/process_images.py

# 6. 生成 credits.json 与 16 类审图网格 review/*.png
python3 food-lib/scripts/generate_credits.py
python3 food-lib/scripts/render_review.py

# 7. 运行全量校验并输出 validation_report.txt（0 errors 返回 0）
python3 food-lib/scripts/validate.py
```

---

## 3. 各分类实际条数与计划对照

总条目数 **1,088 条**（位于 900–1,200 目标区间内），固定使用 16 个分类 key，100% 保留现有 `BuiltinFoods.kt` 的全部 64 个 key：

| 顺序 | 分类 key | 中文名 | 计划条数 | 实际条数 | 差值 | 差异原因说明 |
|---:|---|---|---:|---:|---:|---|
| 1 | `staple` | 主食 | 100 | **99** | -1 | 去重合并了与 `vegetable` 重复的生莲藕 (`lotus_root_raw`)，保留 99 条常用主食与干/熟对 |
| 2 | `pastry` | 面点早点 | 70 | **70** | 0 | 与计划一致 |
| 3 | `meat` | 畜禽肉 | 90 | **90** | 0 | 与计划一致 |
| 4 | `seafood` | 水产 | 50 | **50** | 0 | 与计划一致 |
| 5 | `egg_dairy` | 蛋奶 | 45 | **45** | 0 | 与计划一致 |
| 6 | `soy` | 豆制品 | 35 | **35** | 0 | 与计划一致 |
| 7 | `vegetable` | 蔬菜菌藻 | 120 | **121** | +1 | 保留 `stir_fry_greens` 与 `salad` 等旧内置 key 及高频蔬菜，净增 1 条 |
| 8 | `fruit` | 水果 | 75 | **75** | 0 | 与计划一致 |
| 9 | `nut` | 坚果种子 | 30 | **30** | 0 | 与计划一致 |
| 10 | `dish` | 家常菜 | 200 | **206** | +6 | 补齐高频国民菜，并拆分纯菜 `huangmenji_dish`（黄焖鸡，不含米饭）避免与 `huangmenji` 盖饭混淆 |
| 11 | `soup` | 汤羹 | 30 | **30** | 0 | 与计划一致 |
| 12 | `takeout` | 快餐盖饭 | 80 | **82** | +2 | 补齐常见国民盖饭/粉面（含 `beef_noodle`、`egg_fried_rice` 等旧 key），净增 2 条 |
| 13 | `snack` | 零食甜点 | 50 | **50** | 0 | 与计划一致 |
| 14 | `drink` | 饮品 | 60 | **60** | 0 | 与计划一致 |
| 15 | `condiment` | 油脂调味 | 30 | **30** | 0 | 与计划一致 |
| 16 | `supplement` | 健身补剂 | 15 | **15** | 0 | 与计划一致 |
| | **合计** | | **1,080** | **1,088** | **+8** | |

---

## 4. 数据质量等级与来源统计

### 4.1 分布汇总

| 质量等级 (`quality`) | 来源方法 (`method`) | 条数 | 占比 | 说明 |
|---|---|---:|---:|---|
| `measured` | `usda` | **552** | 50.7% | 直接映射 USDA Foundation / SR Legacy / FNDDS 实测数据 |
| `measured` | `label` | **28** | 2.6% | 通用型无糖饮品、国内主流通用食品（如魔芋丝/香辣魔芋素毛肚/广式腊肠/鸭血/猪血/淀粉火腿肠）与健身补剂营养标签均值 |
| `calculated` | `recipe` | **501** | 46.0% | 中式菜肴、面点早点、汤羹、盖饭快餐、现制饮品及熟制折算食材，由底层 USDA/库内食材 + 烹调油 + `cooked_yield` 确定性重算 |
| `calculated` | `label` | **1** | 0.1% | `bcaa_powder`（游离支链氨基酸按 4 kcal/g 折算能量，`protein` 记 `0.0` 不与完整蛋白混算） |
| `estimated` | `estimate` | **6** | 0.6% | USDA 缺失或加工脱盐后无法直接取用的中国特色食材，仅 6 条 |
| **合计** | | **1,088** | **100.0%** | `measured` 580 条（53.3%）、`calculated` 502 条（46.1%）、`estimated` 6 条（0.6%） |

### 4.2 `estimated` 条目完整列表（6 条）

| key | 名称 | 分类 | 每 100 g (kcal / P / C / F / Na) | 估算依据（同步记于 `sources.json`） |
|---|---|---|---|---|
| `basa_raw` | 巴沙鱼(生) | `seafood` | 82 / 14.5 / 0.0 / 2.6 / 280 | USDA 无越南巴沙鱼柳 (*Pangasius*) 官方条目；依据公开水产成分研究（Food Sci Nutr 2015，冻巴沙鱼柳蛋白 12.5–14.5 g/100 g）与市售常见冻鱼柳营养区间估算 |
| `jellyfish` | 海蜇皮 | `seafood` | 36 / 5.5 / 0.0 / 1.4 / 650 | 宏量参考 USDA `168129` 盐渍海蜇实测，钠按清水充分漂洗脱盐后的即食海蜇皮常见区间估算（未漂洗原值 9,690 mg） |
| `houttuynia` | 折耳根 | `vegetable` | 44 / 2.2 / 7.8 / 0.4 / 20 | USDA 无鱼腥草条目，按公开植物成分资料典型鲜折耳根 (*Houttuynia cordata*) 可食根茎估算 |
| `lily_bulb` | 百合(鲜) | `vegetable` | 162 / 3.2 / 36.8 / 0.2 / 12 | USDA 无鲜食用百合条目，按公开植物营养文献典型鲜百合 (*Lilium davidii*) 鳞茎估算 |
| `waxberry` | 杨梅 | `fruit` | 30 / 0.8 / 6.7 / 0.2 / 1 | USDA 无杨梅条目，按公开植物营养资料典型鲜杨梅 (*Myrica rubra*) 去核果肉估算 |
| `hawthorn` | 山楂 | `fruit` | 95 / 0.5 / 22.0 / 0.6 / 5 | USDA 无中国山楂条目，按公开植物成分资料典型鲜山楂 (*Crataegus pinnatifida*) 去核果肉估算 |

---

## 5. 现有 `BuiltinFoods.kt` 64 条变动明细

全部 64 个既有 `key` 100% 保留。逐项程序比对结果：
- **22 条**热量与三大宏量与旧内置值完全一致（仅补全纤维/糖/钠、别名、多份量、拼音与图片）：`oats`, `corn`, `potato`, `greek_yogurt`, `chicken_breast`, `pork_tenderloin`, `salmon`, `shrimp`, `broccoli`, `spinach`, `tomato`, `cucumber`, `apple`, `banana`, `orange`, `strawberry`, `blueberry`, `kiwi`, `avocado`, `americano`, `cola_zero`, `orange_juice`。
- **11 条**热量一致（`Δkcal = 0`）、仅宏量同步 USDA 实测值（其中 `white_bread` 与 `beef_lean` 宏量改动较大，其余 9 条仅为 `0.1–0.4 g` 小数微调）：见下表前 2 条及文末说明。
- **31 条**热量与宏量相对旧手写估值有更新。

主要改动明细（含全部 31 条热量变动 + 2 条显著宏量变动，共 33 条，每 100 g / 100 ml）：

| key | 名称 | 旧值 (kcal / P / C / F) | 新值 (kcal / P / C / F) | Δkcal | 来源与改动原因 |
|---|---|---|---:|---:|---|
| `rice` | 米饭 | 116 / 2.6 / 25.9 / 0.3 | 130 / 2.7 / 28.2 / 0.3 | +14 | 换用 USDA SR Legacy `168878` 熟白米饭实测值 |
| `brown_rice` | 糙米饭 | 112 / 2.3 / 23.5 / 0.8 | 123 / 2.7 / 25.6 / 1.0 | +11 | 换用 USDA SR Legacy `169704` 熟糙米饭实测值 |
| `congee` | 白粥 | 46 / 1.1 / 9.9 / 0.3 | 47 / 0.9 / 10.4 / 0.1 | +1 | 改为可重算大米熬粥配方（米水比约 1:7） |
| `mantou` | 馒头 | 223 / 7.0 / 47.0 / 1.1 | 226 / 6.6 / 47.3 / 0.6 | +3 | 改为可重算中筋面粉蒸制配方 |
| `noodles` | 面条(煮) | 110 / 3.6 / 23.8 / 0.4 | 113 / 3.2 / 23.7 / 0.3 | +3 | 改为可重算挂面煮熟吸水配方 |
| `wholewheat_bread` | 全麦面包 | 246 / 12.4 / 41.0 / 3.4 | 252 / 12.4 / 42.7 / 3.5 | +6 | 换用 USDA 全麦吐司实测值 |
| `white_bread` | 白吐司 | 266 / 7.6 / 50.6 / 3.3 | 266 / 8.8 / 49.4 / 3.3 | 0 | 热量一致，蛋白/碳水同步 USDA 实测值 |
| `youtiao` | 油条 | 388 / 6.9 / 51.0 / 17.6 | 387 / 6.8 / 50.9 / 17.2 | -1 | 改为可重算油炸吸油配方 |
| `baozi_pork` | 肉包 | 229 / 8.5 / 33.0 / 7.0 | 209 / 9.2 / 28.2 / 6.4 | -20 | 改为可重算鲜肉包菜谱（面皮 55% + 猪肉白菜馅） |
| `jiaozi_pork` | 水饺(猪肉白菜) | 221 / 9.0 / 26.0 / 9.0 | 203 / 9.7 / 23.8 / 7.5 | -18 | 改为可重算水饺菜谱（水煮熟制吸水后更贴近实测） |
| `guotie` | 煎饺 | 252 / 9.0 / 27.0 / 12.0 | 236 / 9.4 / 23.1 / 11.6 | -16 | 改为水饺加煎制吸油可重算配方 |
| `egg` | 鸡蛋(水煮) | 144 / 13.1 / 1.5 / 9.5 | 155 / 12.6 / 1.1 / 10.6 | +11 | 改用 USDA `173424` 水煮全蛋实测（旧值接近生蛋） |
| `milk` | 牛奶(全脂) | 54 / 3.0 / 3.4 / 3.2 | 61 / 3.1 / 4.8 / 3.2 | +7 | 改用 USDA `171265` 3.25% 全脂牛奶（旧值碳水偏低） |
| `milk_skim` | 脱脂牛奶 | 34 / 3.4 / 5.0 / 0.1 | 35 / 3.4 / 4.8 / 0.2 | +1 | 改用 USDA `169868` 脱脂牛奶实测值 |
| `yogurt` | 酸奶(原味) | 72 / 2.5 / 9.3 / 2.7 | 84 / 3.2 / 11.3 / 3.0 | +12 | 改为全脂无添加糖酸奶 + 约 6.5% 蔗糖市售原味酸奶配方 |
| `tofu` | 豆腐 | 81 / 8.1 / 4.2 / 3.7 | 76 / 8.1 / 1.9 / 4.8 | -5 | 改用 USDA `172476` 常规卤水/石膏豆腐实测值 |
| `whey` | 乳清蛋白粉 | 397 / 80.0 / 8.0 / 5.0 | 352 / 78.1 / 6.2 / 1.6 | -45 | 改用 USDA `173180` 乳清蛋白粉实测（脂肪较低，符合低脂乳清） |
| `chicken_leg` | 鸡腿肉(去皮,熟) | 175 / 27.0 / 0.0 / 7.5 | 179 / 24.8 / 0.0 / 8.2 | +4 | 改用 USDA `172388` 去皮熟鸡腿肉实测值 |
| `beef_lean` | 瘦牛肉(熟) | 190 / 30.0 / 0.0 / 7.5 | 190 / 36.1 / 0.0 / 4.0 | 0 | 改用 USDA `170236` 全瘦熟牛后腿肉（top round, lean）实测（高蛋白低脂） |
| `fish_white` | 清蒸鱼 | 113 / 20.0 / 1.0 / 3.2 | 124 / 23.6 / 0.0 / 2.6 | +11 | 改用 USDA `173694` 熟鲈鱼/白肉鱼实测值 |
| `stir_fry_greens` | 清炒时蔬 | 62 / 1.8 / 3.5 / 4.5 | 63 / 2.2 / 5.1 / 4.4 | +1 | 改为可重算油菜/青菜少油清炒菜谱 |
| `salad` | 蔬菜沙拉(无酱) | 20 / 1.2 / 3.8 / 0.2 | 18 / 1.1 / 4.1 / 0.1 | -2 | 改为生菜/黄瓜/番茄/紫甘蓝无酱混合配方 |
| `peanut` | 花生(烤) | 567 / 26.0 / 16.0 / 49.0 | 587 / 24.4 / 21.3 / 49.7 | +20 | 改用 USDA `173806` 干烤花生实测（旧值 567 为生花生） |
| `latte` | 拿铁(全脂) | 40 / 2.7 / 4.0 / 1.5 | 43 / 2.8 / 4.3 / 1.6 | +3 | 改用 USDA FNDDS `2710386` 全脂拿铁实测 |
| `cola` | 可乐 | 43 / 0.0 / 10.6 / 0.0 | 42 / 0.0 / 10.4 / 0.2 | -1 | 改用 USDA `174852` 常规可乐实测 |
| `kungpao_chicken` | 宫保鸡丁 | 198 / 16.0 / 8.0 / 11.4 | 211 / 16.6 / 8.1 / 12.8 | +13 | 改为家常菜谱确定性计算（鸡胸 + 花生 + 烹调油 14 g） |
| `tomato_egg` | 番茄炒蛋 | 92 / 4.5 / 4.0 / 6.5 | 116 / 5.6 / 4.7 / 8.5 | +24 | 改为家常菜谱计算（2 蛋 + 番茄 + 油 12 g，旧值油量偏低） |
| `pepper_pork` | 青椒肉丝 | 150 / 10.0 / 5.0 / 10.0 | 135 / 11.5 / 6.4 / 7.1 | -15 | 改为瘦猪肉丝 + 青椒 + 家常用油菜谱计算 |
| `mapo_tofu` | 麻婆豆腐 | 129 / 7.0 / 5.0 / 9.0 | 130 / 7.4 / 5.2 / 9.5 | +1 | 改为嫩豆腐 + 肉末 + 豆瓣酱 (`ref: doubanjiang`) + 红油家常菜谱计算 |
| `braised_pork` | 红烧肉 | 404 / 12.0 / 8.0 / 36.0 | 372 / 13.4 / 6.1 / 32.7 | -32 | 改用 USDA Foundation 2026 带皮五花肉 `2727576` 红烧配方计算 |
| `yuxiang_pork` | 鱼香肉丝 | 162 / 9.0 / 9.0 / 10.0 | 150 / 10.2 / 11.9 / 7.1 | -12 | 改为瘦肉丝 + 木耳胡萝卜笋丝 + 鱼香汁菜谱计算 |
| `egg_fried_rice` | 蛋炒饭 | 191 / 5.0 / 27.0 / 7.0 | 174 / 5.1 / 21.1 / 7.4 | -17 | 改为熟米饭 + 鸡蛋 + 葱花 + 炒油配方（与香港 CFS 180–190 接近） |
| `beef_noodle` | 牛肉面 | 94 / 5.0 / 14.0 / 2.0 | 90 / 5.9 / 9.8 / 2.9 | -4 | 改为含牛骨清汤完整单人碗（580 g）配方计算（与香港 CFS 93 接近，钠值更真实） |

*(其余 9 条 `Δkcal = 0` 且仅 0.1–0.4 g 宏量小数对齐 USDA 实测：`sweet_potato` F 0.2→0.1、`soy_milk` C 1.7→1.6、`lettuce` F 0.2→0.1、`grape` C 18.0→18.1、`watermelon` C 7.6→7.5 / F 0.2→0.1、`almond` P 21.0→21.2 / C 22.0→21.6 / F 50.0→49.9、`walnut` P 15.0→15.2 / C 14.0→13.7 / F 65.0→65.2、`dark_chocolate` C 46.0→45.9 / F 43.0→42.6、`beer` C 3.6→3.5。)*

---

## 6. 图片方案、许可统计与共用图片清单

### 6.1 路线与统一规格

- **选定路线**：**路线 B（AI 生成）**。原因：中式家常菜 206 道、早点 70 道、盖饭快餐 82 道以及大量生/熟对比食材在 Wikimedia Commons 严重缺图且背景杂乱；路线 B 借助统一棚拍提示词模板实现了整库 1,057 张高度一致的 45° 高角度柔光摄影、`#F5F4F0` 浅暖灰纯色背景、哑光白瓷/素玻璃器皿，无可见文字、水印、Logo、人手或餐具穿帮（注：Google Gemini 生成图像按官方策略可能携带不可见数字水印 SynthID，所有 WebP 文件已彻底清除 EXIF / XMP / ICC 元数据）。
- **文件规格**：全部为 `320×320` sRGB WebP，经 `scripts/process_images.py` 重建像素缓冲区彻底剥离 `EXIF / XMP / ICCP` 元数据。
- **体积统计**：1,057 张总大小 **7,525,034 B（7.18 MB / 上限 20 MB）**，单张均值 **6.95 KB**（最小 `1.48 KB` `sports_drink.webp`，最大 `14.47 KB` `cold_tofu_skin.webp`，全部远低于 40 KB 上限）。
- **逐类目视审图**：已完成全部 16 类 1,057 张图片的网格目视全检与第二轮 5 张重点重绘/新增复查（`huangmenji_dish`、`iced_americano`、`blueberry_dried`、`taro_boba_milk_tea` 去吸管、`cabbage_pork_stirfry` 改圆盘），**1,057 / 1,057 通过**。

### 6.2 来源与条款分布（完整记录于 `credits.json`）

| 生成通道 / 模型 (`generator`) | 数量 | 占比 | 使用条款 (`terms_url`) |
|---|---:|---:|---|
| `Google Gemini Batch API (models/gemini-nano-banana-2.1)` | **823** | 77.9% | `https://ai.google.dev/gemini-api/terms` |
| `Google Gemini API (models/gemini-nano-banana-2.1)` | **205** | 19.4% | `https://ai.google.dev/gemini-api/terms` |
| `Google AI Studio (models/gemini-nano-banana-2.1)` | **27** | 2.6% | `https://ai.google.dev/gemini-api/terms` |
| `Antigravity image-generator (Google Gemini image generation)` | **2** | 0.2% | `https://ai.google.dev/gemini-api/terms` |
| **合计（`origin: "generated"`）** | **1,057** | **100.0%** | |

### 6.3 共用图片清单（31 条外观几乎一致的变体）

| 分类 | 条目 key | 条目名称 | 共用图片文件 | 主图条目 |
|---|---|---|---|---|
| `staple` | `glutinous_rice_flour` | 糯米粉 | `wheat_flour.webp` | 小麦面粉 |
| `staple` | `lamian_noodles` | 拉面(煮) | `noodles.webp` | 面条(煮) |
| `staple` | `purple_rice` | 紫米饭 | `black_rice.webp` | 黑米饭 |
| `pastry` | `jiaozi_beef_onion` | 水饺(牛肉洋葱) | `jiaozi_pork.webp` | 水饺(猪肉白菜) |
| `pastry` | `jiaozi_pork_scallion` | 水饺(猪肉大葱) | `jiaozi_pork.webp` | 水饺(猪肉白菜) |
| `egg_dairy` | `milk_lowfat` | 低脂牛奶 | `milk.webp` | 牛奶(全脂) |
| `egg_dairy` | `milk_skim` | 脱脂牛奶 | `milk.webp` | 牛奶(全脂) |
| `egg_dairy` | `milk_buffalo` | 水牛奶 | `milk.webp` | 牛奶(全脂) |
| `egg_dairy` | `milk_lactose_free` | 无乳糖牛奶 | `milk.webp` | 牛奶(全脂) |
| `egg_dairy` | `milk_goat` | 羊奶 | `milk.webp` | 牛奶(全脂) |
| `egg_dairy` | `yogurt_unsweetened` | 无添加糖酸奶 | `yogurt.webp` | 酸奶(原味) |
| `egg_dairy` | `yogurt_skim` | 脱脂酸奶 | `yogurt.webp` | 酸奶(原味) |
| `egg_dairy` | `greek_yogurt_whole` | 希腊酸奶(全脂) | `greek_yogurt.webp` | 希腊酸奶(无糖) |
| `egg_dairy` | `milk_powder_skim` | 脱脂奶粉 | `milk_powder.webp` | 奶粉(全脂) |
| `soy` | `soy_milk_sweet` | 甜豆浆 | `soy_milk.webp` | 无糖豆浆 |
| `drink` | `cola_zero` | 无糖可乐 | `cola.webp` | 可乐 |
| `drink` | `jasmine_tea` | 茉莉花茶(无糖) | `green_tea.webp` | 绿茶(无糖) |
| `drink` | `latte_oat` | 拿铁(燕麦奶) | `latte.webp` | 拿铁(全脂) |
| `drink` | `latte_skim` | 拿铁(脱脂) | `latte.webp` | 拿铁(全脂) |
| `drink` | `milk_tea_full_sugar` | 珍珠奶茶(全糖) | `milk_tea_half_sugar.webp` | 珍珠奶茶(半糖) |
| `drink` | `milk_tea_no_sugar` | 珍珠奶茶(不另加糖) | `milk_tea_half_sugar.webp` | 珍珠奶茶(半糖) |
| `drink` | `baijiu_38` | 白酒(38度) | `baijiu_52.webp` | 白酒(52度) |
| `drink` | `lemon_soda_zero` | 无糖柠檬汽水 | `lemon_soda.webp` | 柠檬汽水 |
| `condiment` | `canola_oil` | 菜籽油 | `vegetable_oil.webp` | 植物油 |
| `condiment` | `corn_oil` | 玉米油 | `vegetable_oil.webp` | 植物油 |
| `condiment` | `peanut_oil` | 花生油 | `vegetable_oil.webp` | 植物油 |
| `condiment` | `sunflower_oil` | 葵花籽油 | `vegetable_oil.webp` | 植物油 |
| `condiment` | `dark_soy_sauce` | 老抽 | `light_soy_sauce.webp` | 生抽 |
| `supplement` | `whey_isolate` | 分离乳清蛋白 | `whey.webp` | 乳清蛋白粉 |
| `supplement` | `casein_protein` | 酪蛋白粉 | `whey.webp` | 乳清蛋白粉 |
| `supplement` | `protein_bar_low_carb` | 低碳蛋白棒 | `protein_bar.webp` | 蛋白棒 |

---

## 7. 营养全量审核、独立审校修复与公开资料核对

### 7.1 第一轮全量 AI 数值复核（6 组 24 条）

1. **五花肉系 14 条**：`pork_belly_raw` 换用 USDA Foundation 2026 带皮生五花 (`2727576`, 385 kcal / F 35.8 g)；`pork_belly_cooked` 等改用 FNDDS 实测熟五花 (`2705901`, 404 kcal / F 32.2 g)，同步修正红烧肉、东坡肉、回锅肉、梅菜扣肉、腊肉、烤五花肉。
2. **白切鸡 / 葱油鸡 / 盐焗鸡 3 条**：基底改用 USDA 水煮带皮鸡 (`171051`, 219 kcal / F 12.6 g)，热量回归 226–246 kcal。
3. **蛋挞 (`egg_tart`)**：调整起酥皮与蛋奶液配比，由 `427 kcal` 修正为 `336 kcal`。
4. **隆江猪脚饭 / 鸭腿饭 2 条**：换用熟炖猪蹄 (`168290`) / 带皮熟鸭腿 (`171112`) 并补计卤汁油。
5. **海螺肉(熟) (`whelk_cooked`)**：改由生海螺 `171983` 按水煮出品率 `0.78` 计算（176 kcal / P 30.5 g）。
6. **中国特色形态 3 条**：`ham_sausage` 改淀粉火腿肠营养标签均值；`soybean_sprouts` 换蒸熟黄豆芽 `168460`；`jellyfish` 按即食脱盐海蜇皮修正钠值。

### 7.2 第二轮独立审校系统修复（8 组 P0 + 高价值 P1/P2 + 5 张图）

经独立 AI 审校后，系统性修复全部 8 组 P0 问题与高价值 P1/P2 项：
1. **命名与部位纠偏**：`chicken_drumstick_raw/cooked` 由误标「鸡翅根」修正为「鸡小腿(生/熟)」（别名「琵琶腿」），与 `key`、USDA `172373/173612`、份量及图片 100% 对齐；`konjac_snack` 去商业品名「魔芋爽」改「香辣魔芋素毛肚」；`brussels_sprouts` 错别字改「抱子甘蓝」（保留「孢子甘蓝」别名）。
2. **AI 匹配拆解与高频别名补全**：新增纯菜 `huangmenji_dish`（「黄焖鸡」，280 g 去骨不含饭），`huangmenji` 移除裸别名「黄焖鸡」仅匹配「黄焖鸡米饭/盖饭」；补全 `鸡胸脯肉`、`兰州牛肉面`、`油泼扯面`、`炸鸡腿`、`猪排骨`、`牛腩`、`脆皮鸡肉卷` 等高频别名；区分 `malatang_sesame`（pop 5）vs `malatang_clear`（pop 4）与 `shaomai_pork`（pop 4）vs `shaomai_sticky_rice`（pop 3），消除 base-match 并列歧义。
3. **份量语义与口径统一**：`coconut_chicken` 移除与含汤 `per100` 冲突的「1 份(净肉)」单位；`tremella_dried` 修正为合理干重「1 小朵 15 g / 1 大朵 30 g」；`laziji` 移除不可食干辣椒壳虚高碳水/纤维；`validate.py` 新增含汤/净肉冲突硬校验。
4. **物种映射纠正**：`squid_cooked` 改由 `squid_raw` 按熟制出品率 `0.72` 重算（消除原墨鱼 `172010` 错配）；`basa_raw` 改为基于 Pangasius 文献的 `estimated`（82 kcal / P 14.5 g），`basa_cooked` 由其重算；`hairtail_cooked` 统一由 `173673` 重算；`sardine_canned` 移除误导别名「秋刀鱼(近似)」；`jellyfish` 降级为 `estimated`。
5. **通用配方占位原料替换**：全面替换 11 道菜中滥用的普通豆腐 `173788`（改为真实 `yuba_dry`/`tofu_skin`/`tofu_dried_spiced`/`qianye_tofu`/`fish_ball`/`nian_gao`）；21 道川菜/盖饭豆瓣酱改引 `doubanjiang`；皮蛋菜改引 `century_egg`；广式腊肠改建真实甜味广式腊肠并同步下游 5 道菜；凉拌折耳根改引 `houttuynia`；啤酒鸭/三杯鸡/东坡肉等改引 `cooking_wine`。
6. **汤面与盐渍食品钠值纠偏**：`salted_duck` 改盐水卤制配方（Na `65→917 mg/100g`）；20+ 道汤面/粉面/麻辣烫/冒菜/水煮菜/汤品将自来水 `173647` 换为 USDA 真实牛/鸡/猪骨高汤（`171538`/`174536`/`171542`）；`mapo_tofu_rice_bowl`、`chicken_katsu_rice`、`zhajiangmian`、`reganmian`、`guilin_rice_noodle` 补齐底盐与腌料酱汁，单份钠回到合理中餐区间。
7. **无糖标签诚实化与补剂口径**：`milk_tea_no_sugar` 改名「珍珠奶茶(不另加糖)」、`yogurt_unsweetened` 改名「无添加糖酸奶」、`almond_milk` 改名「杏仁奶(无添加糖)」，清除实际含糖 > 0.5 g 条目的「零糖/无糖」别名；`bcaa_powder` 设 `protein: 0.0`（游离氨基酸不计入完整蛋白质）；清空全部 `note` 中的内部术语并在 `validate.py` 中强制拦截。
8. **图片 5 项精修**：新增 `huangmenji_dish.webp` 与独立带冰块 `iced_americano.webp`；重绘干瘪褶皱 `blueberry_dried.webp`、无吸管 `taro_boba_milk_tea.webp` 与圆盘 `cabbage_pork_stirfry.webp`，全部目视通过。

### 7.3 30 条跨全 16 分类公开参考抽查表（每 100 g / 100 ml）

对照独立于 USDA 的公开食物成分参考（香港食物安全中心 CFS 营养资料查询系统、日本文部科学省 MEXT 日本食品标准成分表、英国 McCance & Widdowson CoFID）：

| # | 分类 | key | 名称 | 本库 kcal (P/C/F) | 外部公开参考 kcal | 参考来源 | 核对结论 |
|---:|---|---|---|---:|---:|---|---|
| 1 | `staple` | `rice` | 米饭 | 130 (2.7/28.2/0.3) | 130–156 | MEXT (156 偏干短粒) / CoFID (131) | 吻合（长粒含水差异正常） |
| 2 | `staple` | `mantou` | 馒头 | 226 (6.6/47.3/0.6) | 220–260 | 东亚地区面点公开均值 | 吻合 |
| 3 | `staple` | `oats` | 燕麦片(干) | 379 (13.2/67.7/6.5) | ~389 | UK CoFID | 误差 < 3% |
| 4 | `pastry` | `youtiao` | 油条 | 387 (6.8/50.9/17.2) | 350–400 | 东亚地区油炸面点公开均值 | 吻合 |
| 5 | `pastry` | `baozi_pork` | 肉包 | 209 (9.2/28.2/6.4) | 200–240 | HK CFS 点心区间 | 吻合 |
| 6 | `meat` | `chicken_breast` | 鸡胸肉(熟) | 165 (31.0/0.0/3.6) | ~165 | UK CoFID | 完全一致 |
| 7 | `meat` | `beef_lean` | 瘦牛肉(熟) | 190 (36.1/0.0/4.0) | 180–205 | UK CoFID / MEXT | 吻合 |
| 8 | `meat` | `pork_belly_raw` | 五花肉(生) | 385 (15.2/0.0/35.8) | 350–395 | MEXT 五花肉区间 | 吻合 |
| 9 | `seafood` | `salmon` | 三文鱼(熟) | 206 (22.1/0.0/12.4) | 190–220 | UK CoFID (养殖大西洋鲑) | 吻合（MEXT 130–140 为低脂野生秋鲑） |
| 10 | `seafood` | `shrimp` | 虾仁(熟) | 99 (24.0/0.2/0.3) | 85–105 | MEXT / CoFID | 吻合 |
| 11 | `egg_dairy` | `egg` | 鸡蛋(水煮) | 155 (12.6/1.1/10.6) | 142–155 | MEXT (生142) / CoFID (煮147–155) | 吻合 |
| 12 | `egg_dairy` | `milk` | 牛奶(全脂) | 61 (3.1/4.8/3.2) | 60–63 | UK CoFID | 完全吻合 |
| 13 | `soy` | `tofu` | 豆腐 | 76 (8.1/1.9/4.8) | 72 | MEXT (木棉豆腐) | 吻合 |
| 14 | `soy` | `soy_milk` | 无糖豆浆 | 33 (2.9/1.6/1.6) | 33–43 | UK CoFID (无糖 33–35) | 完全吻合 |
| 15 | `vegetable` | `broccoli` | 西兰花(焯水) | 35 (2.4/7.2/0.4) | 27–35 | MEXT / CoFID | 吻合 |
| 16 | `vegetable` | `tomato` | 番茄 | 18 (0.9/3.9/0.2) | 18–20 | MEXT / CoFID | 完全吻合 |
| 17 | `fruit` | `apple` | 苹果 | 52 (0.3/13.8/0.2) | 51–56 | CoFID (51) / MEXT (54–60) | 吻合 |
| 18 | `fruit` | `banana` | 香蕉 | 89 (1.1/22.8/0.3) | 86–93 | MEXT | 完全吻合 |
| 19 | `nut` | `almond` | 杏仁 | 579 (21.2/21.6/49.9) | 554–612 | UK CoFID | 吻合 |
| 20 | `dish` | `tomato_egg` | 番茄炒蛋 | 116 (5.6/4.7/8.5) | 100–140 | HK CFS / 家常菜参考 | 吻合 |
| 21 | `dish` | `kungpao_chicken` | 宫保鸡丁 | 211 (16.6/8.1/12.8) | 150–222 | 公开餐饮营养参考 | 吻合 |
| 22 | `dish` | `braised_pork` | 红烧肉 | 372 (13.4/6.1/32.7) | 310–404 | 公开中餐成分参考 | 吻合 |
| 23 | `soup` | `tomato_egg_soup` | 番茄蛋花汤 | 32 (2.0/1.8/1.9) | 25–40 | 家常清汤配方参考 | 吻合 |
| 24 | `takeout` | `egg_fried_rice` | 蛋炒饭 | 174 (5.1/21.1/7.4) | 180–190 | HK CFS 炒饭研究 | 误差 < 6% |
| 25 | `takeout` | `beef_noodle` | 牛肉面 | 90 (5.9/9.8/2.9) | ~93 | HK CFS 汤面研究（连汤） | 误差 < 4% |
| 26 | `snack` | `egg_tart` | 蛋挞 | 336 (6.8/28.2/22.0) | 310–370 | HK CFS（港式 310–320 / 葡式至 370） | 居中吻合 |
| 27 | `snack` | `dark_chocolate` | 黑巧克力(70%) | 598 (7.8/45.9/42.6) | 550–600 | UK CoFID | 吻合 |
| 28 | `drink` | `latte` | 拿铁(全脂) | 43 (2.8/4.3/1.6) | 40–55 | HK CFS 无糖拿铁区间 | 吻合 |
| 29 | `condiment` | `olive_oil` | 橄榄油 | 884 (0.0/0.0/100.0) | 884–899 | USDA / UK CoFID | 吻合 |
| 30 | `supplement` | `whey` | 乳清蛋白粉 | 352 (78.1/6.2/1.6) | 350–390 | 主流低脂乳清蛋白标签均值 | 吻合 |

---

## 8. `validate.py` 校验结论与全部 68 条警告解释

运行 `python3 food-lib/scripts/validate.py` 结果：**`RESULT: PASS (0 errors)`**，共 **68 条警告**（见 `food-lib/validation_report.txt`），逐类解释如下：

### 8.1 能量公式差异警告（13 条，均属营养学标准计法正常现象）

`validate.py` 用通用公式 `4P + 4C + 9F + 7A` 核对总热量，而 USDA 对高膳食纤维/有机酸食物使用特定 Atwater 系数，游离氨基酸按 FDA 口径不计入完整蛋白质：
- **高纤维麸皮/干菌藻/谷豆（USDA 实测 8 条）**：`oat_bran`（246 vs 397，纤维 15.4 g）、`wheat_bran`（216 vs 358，纤维 42.8 g）、`corn`（96 vs 111）、`laver_dried`（298 vs 373）、`shiitake_dried`（296 vs 349）、`soybean_sprouts`（81 vs 101）、`wood_ear_dried`（284 vs 335，纤维 70.1 g）、`tremella_dried`（284 vs 335，纤维 70.1 g）——均直接取自 USDA 实测值。
- **干菌菇脱水重算（1 条）**：`morel_dried`（282 vs 346，纤维 25.5 g）由 USDA 鲜羊肚菌 `169395` 按干制折算系数计算，高膳食纤维继承 USDA 特定 Atwater 系数。
- **有机酸类（3 条）**：`lemon`（29 vs 44）、`lime`（30 vs 47）、`vinegar`（21 vs 3.6，醋酸能量不计入碳水）——均属 USDA 标准计法。
- **游离氨基酸补剂（1 条）**：`bcaa_powder`（340 vs 0.0）按法规口径将游离支链氨基酸不计入完整蛋白质（`protein = 0.0`），但仍按约 4 kcal/g 计入实际代谢热量 340 kcal/100 g。

### 8.2 多音字拼音人工确认（48 条，全部确认读音正确）

已逐一核验全部 48 条含多音字食物的全拼 `pinyin` 与首字母 `initials`，确认 100% 符合食物语境读音：
- **「茄」读 `qié`**（14 条）：`tomato` (`fanqie`)、`eggplant_raw`/`steamed` (`qiezi`)、`braised_eggplant`、`minced_pork_eggplant`、`tomato_beef_brisket`、`tomato_egg`、`yuxiang_eggplant`、`cold_eggplant`、`roasted_garlic_eggplant`、`tomato_egg_soup`、`spaghetti_bolognese`、`tomato_egg_rice_bowl`、`tomato_juice`、`ketchup`。
- **「炸」在食物烹饪中读 `zhá`（无声调 `zha`）**（8 条）：`zhagao`、`chicken_fried_meat`、`prawn_fried`、`crispy_chicken_wrap`、`fried_chicken_nuggets`、`fried_chicken_wings`、`zhajiangmian`、`fried_chicken_drumstick`。
- **「角」读 `jiǎo`**（5 条）：`croissant` (`niujiaobao`)、`hyacinth_bean` (`biandoujiao`)、`yangjiaomi_melon` (`yangjiaomi`)、`minced_pork_beans` (`roumodoujiao`)、`braised_bean_noodle` (`doujiaomenmian`)。
- **「泡」在泡菜/泡椒/泡芙/气泡中读 `pào`**（5 条）：`kimchi` (`paocai`)、`pickled_chili_chicken_feet` (`paojiaofengzhao`)、`cream_puff` (`paofu`)、`sparkling_water` (`qipaoshui`)、`sparkling_wine` (`qipaojiu`)。
- **「蛤」在蛤蜊/花蛤中读 `gé`**（3 条）：`clam` (`geli`)、`spicy_stir_fried_clams` (`lachaohuage`)、`clam_winter_melon_soup` (`gelidongguatang`)。
- **「血」读书面音 `xuè`**（2 条）：`duck_blood` (`yaxue`)、`pork_blood` (`zhuxue`)。
- **「扁」读 `biǎn`**（2 条）：`lentil_cooked` (`xiaobiandou`)、`hyacinth_bean` (`biandoujiao`，与上「角」同条)。
- **「折」在折耳根中读 `zhé`**（2 条）：`houttuynia` (`zheergen`)、`cold_houttuynia` (`liangbanzheergen`)。
- **「曲」在曲奇中读 `qū`**（2 条）：`butter_cookie` (`quqibinggan`)、`protein_cookie` (`danbaiquqi`)。
- **「露」在杨枝甘露/核桃露中读 `lù`**（2 条）：`mango_pomelo_sago` (`yangzhiganlu`)、`walnut_drink` (`hetaolu`)。
- **「重」在重庆小面中读 `chóng`**（1 条）：`chongqing_xiaomian` (`chongqingxiaomian`，已在 `pinyin_table.json` 词组覆盖修正)。
- **「蔓」在蔓越莓干中读 `màn`**（1 条）：`cranberry_dried` (`manyuemeigan`)。
- **「臭」在臭豆腐中读 `chòu`**（1 条）：`stinky_tofu` (`choudoufu`)。

### 8.3 `sugar-claim` 命名一致性提示（1 条）

- `greek_yogurt`（`希腊酸奶(无糖)`，天然乳糖 `3.2 g/100 g`）：为兼容旧版 `BuiltinFoods.kt` 64 条内置显示名保留原名，已在 `note` 明确标注「脱脂无添加蔗糖, 含少量天然乳糖」。其余实际含糖 > 0.5 g 的条目均已规范改用「无添加糖 / 不另加糖」。

### 8.4 `estimated` 估算条目警告（6 条）

`basa_raw`、`jellyfish`、`houttuynia`、`lily_bulb`、`waxberry`、`hawthorn`，完整依据见第 4.2 节与 `sources.json`。

---

## 9. 已知不足与后续可补方向

1. **中式餐馆用油波动**：501 道菜谱按“偏家常标准用油量”计算，实际外卖/重油川湘菜馆用油量可能高出 30%–60%，已在对应条目 `note` 中写明前提，后续可在 App 端提供“少油 / 常规 / 重油”乘数调节。
2. **地方特色小吃与品牌单品**：当前严格不包含任何商业品牌名（符合 §3.4 规范）；后续如需覆盖连锁快餐/奶茶/便利店品牌单品，可作为独立品牌扩展包按需加载，不污染本默认通用库。
3. **维生素与矿物质扩展**：当前按 schema 覆盖了 `kcal`、三大宏量、`fiber`、`sugar`、`sodium` 与 `alcohol`；底层 `raw/usda/` 已留存完整 USDA JSON，后续如 App 需要钙/铁/维 C 等微量元素，可直接在 `build.py` 扩展导出而无需更换数据源。
