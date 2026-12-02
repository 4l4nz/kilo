# 交接:构建 Kilo 默认食物库(含图片)

> 这是一份给执行 agent 的任务说明。请完整读完再动手。和用户沟通用简体中文。

---

## 1. 背景

Kilo 是一个自用的 Android 健身 App(Kotlin Multiplatform + Compose Multiplatform),仓库根目录就是你现在所在的仓库。饮食记录有三种方式:拍照识别、文字描述(都由大模型估算)和搜索食物库。

现在的内置食物库只有 64 条,写死在 `shared/src/commonMain/kotlin/app/kilo/data/BuiltinFoods.kt`,没有图片,每种食物只有一个份量单位,拼音只存了首字母。

食物库在 App 里有三个用处:

1. **搜索**:按名称、拼音搜食物,选份量后记录。
2. **校正 AI 结果**:模型识别出一个食物名后,App 先到食物库里找。找到了就用库里的营养数据(模型只负责估克数),找不到才用模型自己估的数字并标记「估算」。所以**库里的数据比模型估的更可信,覆盖面和准确度都直接影响记录质量**。
3. **浏览**(将来):按分类浏览,带图片。

## 2. 任务

产出一套约 **1,000 条**(900–1,200)的默认食物库数据,每条带营养数据、常用份量、别名、拼音、分类和一张图片,并附上每条数据和每张图片的来源记录、构建脚本和校验脚本。

### 范围

- **你做**:数据和图片的收集、计算、整理、校验,全部放在 `tools/food-library/` 目录下。
- **你不做**:不要改 `tools/food-library/` 以外的任何文件,包括 Kotlin 代码、Gradle、数据库结构和其他文档。把数据接入 App 由 Kilo 的开发 agent 负责。
- **git**:提交和推送都等用户明确说了再做。

### 先读这些

| 文件 | 看什么 |
|---|---|
| `shared/src/commonMain/kotlin/app/kilo/data/BuiltinFoods.kt` | 现有 64 条的格式、取值习惯和份量写法 |
| `docs/ai-pipeline.md` §3 | 识别 prompt、App 怎样把模型给的食物名和食物库匹配(§3.6) |
| `docs/PRD.md` FD-04、FD-08、FD-09、§7 的 Food、§12 的 Q5 | 食物库的产品要求和数据来源约定 |

---

## 3. 数据要求

### 3.1 每条食物的字段

| 字段 | 必填 | 说明 |
|---|---|---|
| `key` | 是 | 唯一 id,小写 ASCII 加下划线,如 `kungpao_chicken`。**发布后就不能改**,App 靠它更新已安装的数据 |
| `name` | 是 | 显示名,简体中文常用叫法,见 3.2 |
| `aliases` | 是 | 别名数组,可以为空。见 3.3 |
| `pinyin` | 是 | 名称的全拼,小写、无声调、无空格,括号里的内容不算。如「米饭」→ `mifan` |
| `initials` | 是 | 拼音首字母,如 `mf`。必须和 `pinyin` 对得上 |
| `category` | 是 | 分类 key,见 3.6 |
| `liquid` | 是 | 饮品等按毫升计的为 `true`。为 `true` 时,营养按每 100 ml 计,份量里的 `grams` 表示毫升 |
| `per100` | 是 | 每 100 g 可食部分(液体为每 100 ml)的营养,见 3.4 |
| `units` | 是 | 常用份量,1–3 个,第一个是默认份量,见 3.5 |
| `popularity` | 是 | 1–5,中国城市居民日常吃到的频率,5 最常见。用于搜索结果排序 |
| `image` | 是 | 图片文件名,如 `rice.webp`。外观几乎一样的变体可以指向同一张图 |
| `note` | 否 | 一句话说明计算前提,如「家常做法,每份用油约 10 g」。接入后会显示给用户,不要写来源和推理过程 |

### 3.2 命名规则

- 用大多数人搜索时会输入的叫法,如「番茄」而不是「西红柿」(「西红柿」放进别名)。
- 状态或做法写在**半角括号**里,只在需要区分时加:`鸡蛋(水煮)`、`鸡胸肉(生)`、`燕麦片(干)`。App 用「基本名 + 括号」做匹配,所以括号必须是半角 `(` `)`,基本名放在括号前面。
- 名称尽量不超过 10 个字。
- **不要品牌名**(不要「星巴克拿铁」「麦当劳巨无霸」),只做通用食物。包装食品以后靠扫条码解决。

### 3.3 别名规则

模型识别出的名字五花八门(「白米饭」「水煮蛋」「西红柿炒鸡蛋」)。现在 App 只按名称匹配,接入新库后会先按名称、再按别名匹配。别名是提高命中率的关键:

- 常见食物给 2–5 个别名:同义词、地方叫法、模型常用的说法。
- 有多个做法变体的食物,把**不带括号的基本名**作为别名放到最常见的那个变体上。例如「鸡蛋」放在 `鸡蛋(水煮)` 上,这样模型只说「鸡蛋」时能匹配到它。
- **全库唯一**:一个别名只能属于一条食物,也不能和任何一条的 `name` 相同。

### 3.4 营养数据

`per100` 的字段:

| 字段 | 单位 | 必填 | 精度 |
|---|---|---|---|
| `kcal` | 千卡 | 是 | 整数 |
| `protein` | g | 是 | 1 位小数 |
| `carbs` | g | 是 | 1 位小数(总碳水,含膳食纤维) |
| `fat` | g | 是 | 1 位小数 |
| `fiber` | g | 否 | 1 位小数 |
| `sugar` | g | 否 | 1 位小数 |
| `sodium` | mg | 否 | 整数 |
| `alcohol` | g | 否 | 1 位小数,只有酒类填 |

选填字段不知道就写 `null`,**不要编**。

数值对应的状态:

- 数值对应**名称里写的状态**;名称没写状态时,对应最常见的吃法(米饭是熟的,苹果是去核的生果肉)。克数都是可食部分,去掉骨头、果核、外壳。
- 健身人群常称生重,所以主要的蛋白质来源(鸡胸肉、鸡腿肉、牛肉、猪里脊、三文鱼、虾仁等)要同时有 `(生)` 和 `(熟)` 两条。
- 常称干重的主食(燕麦片、挂面、大米等)同时给 `(干)` 和熟的。
- 成品菜按**端上桌的整份**算,包括吸进去的油和汤汁。默认家常做法,用油量写进 `note`。

### 3.5 份量

- 格式:`{"label": "1 碗", "grams": 150}`。`label` 是数字、空格、量词,如 `1 碗`、`1 个`、`半个`、`1 小把`、`1 个(大)`;`grams` 是这一份可食部分的克数(液体是毫升),取整数。
- 按中国家庭常见份量。和识别 prompt 保持一致:一碗米饭约 150–200 g,一个鸡蛋约 50 g。
- 不用写「100 g」,App 本来就能按克记。

### 3.6 分类

用下面固定的 key,不要自己加分类。目标条数是参考,可以按实际情况调整,在 README 里说明理由。

| key | 名称 | 约多少条 | 包括 |
|---|---|---|---|
| `staple` | 主食 | 100 | 米饭、粥、面条、馒头、面包、粗粮、薯类;干重的米面和燕麦 |
| `pastry` | 面点早点 | 70 | 包子、饺子、馄饨、烧卖、油条、煎饼果子、手抓饼、肠粉、粢饭团 |
| `meat` | 畜禽肉 | 90 | 猪牛羊鸡鸭的常见部位(生 / 熟);火腿肠、培根、午餐肉等加工肉 |
| `seafood` | 水产 | 50 | 鱼、虾、蟹、贝、鱿鱼 |
| `egg_dairy` | 蛋奶 | 45 | 鸡蛋的各种做法、鸭蛋、鹌鹑蛋、牛奶、酸奶、奶酪 |
| `soy` | 豆制品 | 35 | 豆腐、豆浆、豆干、腐竹、毛豆、各种豆子 |
| `vegetable` | 蔬菜菌藻 | 120 | 常见蔬菜(生、焯水、清炒)、菌菇、海带紫菜 |
| `fruit` | 水果 | 75 | |
| `nut` | 坚果种子 | 30 | |
| `dish` | 家常菜 | 200 | 炒菜、烧菜、炖菜、凉菜、蒸菜,覆盖川湘粤鲁等主要菜系的家常菜 |
| `soup` | 汤羹 | 30 | |
| `takeout` | 快餐盖饭 | 80 | 牛肉面、拉面、黄焖鸡米饭、盖浇饭、炒饭炒面、米线、螺蛳粉、麻辣烫;汉堡、披萨、三明治、意面、寿司等通用西式快餐 |
| `snack` | 零食甜点 | 50 | 饼干、蛋糕、冰淇淋、薯片、月饼、粽子、汤圆 |
| `drink` | 饮品 | 60 | 咖啡、茶、奶茶(按糖度分)、果汁、碳酸饮料、酒 |
| `condiment` | 油脂调味 | 30 | 食用油、黄油、常用酱料、糖、蜂蜜 |
| `supplement` | 健身补剂 | 15 | 乳清蛋白粉、增肌粉、通用蛋白棒等 |

### 3.7 现有的 64 条

`BuiltinFoods.kt` 里的 64 个 key 都必须保留,含义不能变(比如 `rice` 必须还是熟米饭),因为用户的饮食记录按 id 关联着它们:

```
rice brown_rice congee mantou noodles wholewheat_bread white_bread oats corn sweet_potato potato youtiao
baozi_pork jiaozi_pork guotie egg milk milk_skim soy_milk yogurt greek_yogurt tofu whey chicken_breast
chicken_leg beef_lean pork_tenderloin salmon shrimp fish_white broccoli spinach tomato cucumber lettuce
stir_fry_greens salad apple banana orange grape watermelon strawberry blueberry kiwi avocado almond walnut
peanut dark_chocolate americano latte cola cola_zero orange_juice beer kungpao_chicken tomato_egg pepper_pork
mapo_tofu braised_pork yuxiang_pork egg_fried_rice beef_noodle
```

- 名称、数值、份量可以修正,但要在 README 里逐条列出改了什么、为什么。
- 注意 `chicken_breast` 等现有条目是熟重。新增的生重条目用新 key(如 `chicken_breast_raw`)。

### 3.8 数据来源

**可以用**:

- **USDA FoodData Central**(公有领域)。记下 FDC ID 和条目描述。
- **按菜谱计算**:成品菜和 USDA 没有的中式食物,用食材(USDA 数据或本库其他条目)加用量加用油,再乘熟制后的重量变化系数,由脚本算出每 100 g。菜谱要记录下来,脚本要能重算出同样的结果。
- 通用食物的典型营养标签(如无糖可乐 0 千卡)。写明依据。
- 用公开资料**抽查核对**数值是否合理。

**不能用**:

- 不能照搬《中国食物成分表》的数值打包,它受版权保护(PRD Q5 已定)。可以用来核对数值是否合理,但不能作为数据来源。
- 不能抓取或照搬薄荷健康、MyFitnessPal、FatSecret、Keep 等 App 或网站的数据库。
- Open Food Facts 是 ODbL 许可,有署名和相同方式共享的要求。通用食物不要用它;确实需要时先问用户。
- 其他来源先问用户。

**质量等级**:每条在来源记录里标一个等级(见 4.3):`measured`(直接来自 USDA 等实测数据)、`calculated`(按菜谱算)、`estimated`(没有可靠来源,凭经验估)。`estimated` 越少越好,全部列在 README 里。

---

## 4. 图片要求

### 4.1 画面

- 每条一张;外观几乎一样的变体可以共用一张(如全脂牛奶和脱脂牛奶)。
- 画的是**名称对应的状态和默认份量**:「米饭」是一碗熟米饭,「鸡胸肉(生)」是一块生鸡胸。
- 正方形,主体居中,占画面 70–80%;俯视或 45° 视角;背景是统一的浅色中性纯色;光线柔和。
- **整套风格统一**:放在一个列表里看,不应该像从不同地方拼来的。
- 不能有:文字、水印、logo、品牌包装、人脸、杂乱背景、多余的其他食物。

### 4.2 文件

- 格式 WebP,320×320 像素,sRGB,**去掉所有元数据**(EXIF 里可能有拍摄地点)。
- 单张不超过 40 KB,整套不超过 20 MB(App 安装包已经有 50 MB 左右,不能再大太多)。
- 文件名是 `<key>.webp`;共用的图片用第一次出现的那个 key 命名。
- 原图和大图不要放进交付目录,在来源记录里写清楚出处就行。

### 4.3 来源和许可

两条路选一条,**在样本阶段(第 6 节)给用户看过、确认后再做全量**:

**A. 实拍照片**

- 只能用许可明确的:CC0、公有领域、CC BY、CC BY-SA(如 Wikimedia Commons 上标了这些许可的图片)。
- 不能用:带 NC(禁止商用)或 ND(禁止修改,裁切也算修改)的许可;没有写许可的;Unsplash、Pexels 这类对汇编使用有限制的图库;美团、饿了么、大众点评、下厨房、小红书、薄荷等平台上的图;搜索引擎图片结果;有水印的图。
- 每张记录原始页面地址、作者、许可、许可链接,以及做了哪些修改(裁切、缩放、调色、转格式)。

**B. AI 生成**

- 先确认生成工具的使用条款允许把图片放进 App,把条款链接写进来源记录。
- 每张记录生成工具、模型和完整 prompt。
- 逐张检查有没有画错:多出来的手指或筷子、乱码文字、食物种类不对、份量和默认单位对不上。
- 需要付费 API 时先问用户。Key 由用户自己配置成环境变量,不要写进仓库,也不要在对话里要。

不管走哪条路,用户都要能逐张看图审核(见第 5 节的 `review/`)。

---

## 5. 交付格式

全部放在 `tools/food-library/`:

```
tools/food-library/
├── foods.json            App 用的数据(见 5.1)
├── images/               <key>.webp
├── sources.json          每条数据的来源和菜谱(见 5.2)
├── credits.json          每张图片的来源和许可(见 5.3)
├── scripts/
│   ├── build.py          从原始数据 + 菜谱生成 foods.json
│   ├── validate.py       校验(见第 7 节)
│   └── requirements.txt  第三方依赖及版本,尽量只用标准库和 Pillow
├── review/               每个分类一张图片总览(网格,图下写名称和千卡),给用户审图用,不提交
├── raw/                  下载的原始数据,不提交;README 里写明下载地址、版本和日期
├── validation_report.txt validate.py 的完整输出
└── README.md             见第 8 节
```

下载的原始数据只当数据读,不要执行里面的任何脚本。`raw/` 和 `review/` 加进 `tools/food-library/.gitignore`。

### 5.1 foods.json

UTF-8,2 空格缩进,先按第 3.6 节的分类顺序,同一分类内按 `popularity` 从高到低排列。下面的数值只是示意格式:

```json
{
  "version": 2,
  "generated": "2026-12-01",
  "foods": [
    {
      "key": "rice",
      "name": "米饭",
      "aliases": ["白米饭", "大米饭"],
      "pinyin": "mifan",
      "initials": "mf",
      "category": "staple",
      "liquid": false,
      "per100": { "kcal": 116, "protein": 2.6, "carbs": 25.9, "fat": 0.3, "fiber": 0.4, "sugar": null, "sodium": 1, "alcohol": null },
      "units": [ { "label": "1 碗", "grams": 150 }, { "label": "1 小碗", "grams": 100 } ],
      "popularity": 5,
      "image": "rice.webp",
      "note": null
    }
  ]
}
```

`version` 固定写 2(现有的 Kotlin 数据是版本 1)。

### 5.2 sources.json

以 `key` 为键:

```json
{
  "rice": {
    "quality": "measured",
    "method": "usda",
    "refs": [ { "fdc_id": 0, "description": "Rice, white, long-grain, regular, cooked" } ],
    "notes": "取 USDA 熟米饭数值"
  },
  "kungpao_chicken": {
    "quality": "calculated",
    "method": "recipe",
    "recipe": {
      "ingredients": [
        { "ref": "chicken_breast_raw", "grams": 150 },
        { "fdc_id": 0, "name": "花生", "grams": 25 },
        { "ref": "vegetable_oil", "grams": 12 }
      ],
      "cooked_yield": 0.85,
      "serving_grams": 200
    },
    "notes": "家常做法"
  }
}
```

- `method` 取 `usda`、`recipe`、`label`、`estimate` 之一。
- 菜谱里的食材用本库的 `ref` 或 USDA 的 `fdc_id`。
- `estimate` 必须在 `notes` 里写清楚估算依据。

### 5.3 credits.json

以图片文件名为键:

```json
{
  "rice.webp": {
    "origin": "photo",
    "source_url": "https://commons.wikimedia.org/wiki/File:...",
    "author": "...",
    "license": "CC BY-SA 4.0",
    "license_url": "https://creativecommons.org/licenses/by-sa/4.0/",
    "changes": "裁成正方形,缩放到 320×320,转 WebP"
  },
  "tomato_egg.webp": {
    "origin": "generated",
    "generator": "工具和模型名",
    "prompt": "完整 prompt",
    "terms_url": "使用条款链接"
  }
}
```

App 会根据这个文件生成第三方许可页面,所以署名信息要准确、完整。

---

## 6. 工作步骤

1. **方案**:读完第 2 节列的文件后,在 README 里写出各分类计划条数、数据来源、图片走 A 还是 B 以及理由。
2. **样本,完成后停下来等用户确认**:做 30 条,覆盖所有分类,其中包含 10 条现有条目。要有完整的字段、图片、来源记录和 `review/` 总览,`validate.py` 能跑通。把样本给用户看,重点请用户确认:
   - 图片风格;
   - 命名和别名的写法;
   - 成品菜数值的计算方式。

   用户确认前不要开始全量。
3. **全量**:按确认后的方案做完全部条目。
4. **自检**:跑 `validate.py` 直到没有错误;逐类看一遍 `review/`;抽查 30 条数值,和公开资料对比,把抽查结果写进 README。
5. **交付**:写完 README,向用户报告(内容见第 8 节)。

---

## 7. 校验(validate.py)

报错(有任何一条就返回非 0):

- `foods.json` 能解析,每条必填字段齐全,类型正确。
- `key`、`name` 全库唯一;`key` 只含 `[a-z0-9_]`;别名全库唯一,而且不和任何 `name` 相同。
- 第 3.7 节的 64 个 key 都在。
- `category` 在第 3.6 节的列表里;`popularity` 是 1–5。
- `initials` 和 `pinyin` 一致;`pinyin` 只含小写字母。
- 名称里没有全角括号。
- 数值范围:`kcal` 0–900;蛋白质 + 碳水 + 脂肪 + 酒精不超过 100(膳食纤维和糖已经算在碳水里);`fiber`、`sugar` 都不超过 `carbs`;所有数值不为负。
- `units` 1–3 个,`grams` 大于 0。
- 每条的 `image` 文件存在,是 320×320 的 WebP,没有元数据,不超过 40 KB;图片总大小不超过 20 MB。
- 每张图片在 `credits.json` 里有记录,许可在 4.3 的允许范围内(或 `origin` 是 `generated` 且字段齐全)。
- 每条在 `sources.json` 里有记录;`recipe` 方式的条目用 `build.py` 重算的结果和 `foods.json` 一致。

警告(要在 README 里逐条解释):

- 能量对不上:`4×蛋白质 + 4×碳水 + 9×脂肪 + 7×酒精` 和 `kcal` 相差超过 15%,并且超过 15 千卡。
- 份量看起来不合理,比如一碗超过 700 g、一个水果超过 500 g。
- `estimated` 等级的条目。
- 拼音里有多音字的条目(列出来人工确认,比如「薄荷」读 bohe)。

---

## 8. README 和最终报告

`README.md` 包括:

- 怎样重新构建:下载哪些原始数据(地址、版本、日期),跑哪些命令。
- 各分类实际条数,和计划不一样的说明原因。
- 质量等级统计,`estimated` 条目的完整列表。
- 现有 64 条里改了哪些、改前改后的数值、原因。
- 图片:走的哪条路,许可分布,共用图片的条目,总大小。
- 抽查核对结果。
- 已知的不足和以后可以补的方向。

最终向用户报告时,用几句话说清楚:做了多少条、图片怎么来的、有哪些需要用户拿主意的问题。报告还要附上 `validation_report.txt` 的结论。

---

## 9. 接入时会怎么用(供参考,不是你的任务)

你交付后,Kilo 的开发 agent 会:把 `foods.json` 和图片打包进 App;数据库加上别名、分类、多个份量、图片和选填营养字段;按全拼、首字母和别名搜索,按 `popularity` 排序;AI 识别结果按「名称 → 别名 → 基本名」的顺序匹配;在搜索列表和识别确认页显示图片;加一个第三方许可页面。

所以对接入影响最大的是:`key` 稳定、别名唯一、数值对应的状态写清楚、图片许可记录完整。
