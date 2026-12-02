# Kilo AI 流程与 Prompt

| 项 | 内容 |
|---|---|
| 对应版本 | v0.2.0-beta.3(commit 49187e7);§3.6 食物库匹配按接入食物库后的代码更新 |
| 整理日期 | 2026-11-26 |
| 代码目录 | `shared/src/commonMain/kotlin/app/kilo/ai/`(下文路径都相对 `shared/src/commonMain/kotlin/app/kilo/`) |
| 来源 | 文中的 prompt、工具定义和请求体都是跑代码导出的原文,不是手抄。改了 prompt 或工具请同步更新本文 |

模型选型、价格和各服务商怎么配置见 [ai-models.md](ai-models.md),本文只讲 Kilo 怎么调用模型。

> 英文界面(2026-11-30 起):下文是中文版原文。英文模式下,提示词、工具说明和今日数据换成代码里 `tr()` 的英文版,模型用英文回复;识别和 `log_food` 多一个 `name_zh` 字段,用中文名匹配食物库。详见 [i18n.md](i18n.md)。

---

## 1. 总览

Kilo 里调用模型的地方一共 4 个:

| # | 入口 | 什么时候调用 | 发给模型什么 | 拿回来做什么 | 主要代码 |
|---|---|---|---|---|---|
| A | 识别食物 | 记一餐时拍照、选图或输入文字 | 识别 prompt + 照片或文字 + 1 个工具 `record_foods` | 解析成草稿 → 确认页 → 写入饮食记录 | `ai/FoodAi.kt`、`ui/food/FoodFlowViewModel.kt` |
| A′ | 确认页 AI 更正 | 确认页「哪里不对?告诉 AI」 | 同 A,user 消息换成「原结果 + 更正」 | 整个草稿列表替换成新结果 | 同上 |
| B | AI 对话 | AI 页发一条消息(可带一张照片) | 对话规则 + 今日数据 + 最近 12 条消息 + 9 个工具 | 最多 5 轮工具调用;记录类生成卡片,确认后写入 | `ai/ChatAgent.kt`、`ai/ChatTools.kt`、`ai/ChatContext.kt`、`ui/chat/ChatViewModel.kt`、`data/ChatRepository.kt` |
| C | 每日一句 | 今日页,当天记录有变化时 | 一句话 prompt + 今天的数字,不带工具 | 显示在今日页的提示卡片 | `ai/DailyTip.kt`、`ui/today/TodayViewModel.kt` |
| D | 连接测试 | 「AI 设置 → 连接测试」 | 工具探测 + 看图探测 | 连接 / 工具 / 看图三项结果 | `ai/OpenAiCompatibleClient.kt`、`ui/settings/AiSettings.kt` |

四个入口共用一个客户端,调用方只拼一种格式:

```
FoodAi / ChatAgent / DailyTipService / 连接测试
    │  都拼成 OpenAI chat-completions 格式:{model, messages, tools}
    ▼
OpenAiCompatibleClient.send()  按「服务商」分三路
    ├─ OpenAI 兼容      原样 POST {Base URL}/chat/completions
    ├─ Google Gemini    GeminiNative 翻译 → POST {Base URL}/models/{model}:generateContent
    └─ Anthropic Claude AnthropicNative 翻译 → POST {Base URL}/v1/messages
    ▼
回复也翻译回 chat-completions 格式,调用方统一读 choices[0].message 的 content 和 tool_calls
```

所有调用的共同点:

- 一次请求等一次完整回复,不用流式输出。
- 不设 `temperature`、`top_p`,不设 `tool_choice`(不强制模型调用工具)。
- OpenAI 兼容和 Gemini 不设最大输出长度;Anthropic 必须设,固定 16000。
- 不用 prompt 缓存。
- 四个入口用同一套模型配置(服务商、Base URL、模型、Key),不能分别指定模型。

---

## 2. 传输层

### 2.1 三种协议

| 服务商 | 请求地址 | 鉴权 | 额外参数 |
|---|---|---|---|
| OpenAI 兼容 | `{Base URL}/chat/completions`;Base URL 已经以 `/chat/completions` 结尾就不再追加 | `Authorization: Bearer {Key}` | 无 |
| Google Gemini | `{Base URL}/models/{模型}:generateContent`;Base URL 留空时用 `https://generativelanguage.googleapis.com/v1beta`;模型名前的 `models/` 会去掉 | `x-goog-api-key: {Key}` | `gemini-3*` / `gemini-4*` 加 `thinkingLevel: "low"` |
| Anthropic Claude | `{Base URL}/v1/messages`;Base URL 以 `/v1` 结尾时补 `/messages`;留空时用 `https://api.anthropic.com` | `x-api-key: {Key}`、`anthropic-version: 2026-10-21` | `max_tokens: 16000`、`effort: "low"`、服务端备用模型(见 2.3) |

配置怎样算「填好了」(`AiConfig.isComplete`):模型必填;OpenAI 兼容还要填 Base URL。**Key 不是必填**(方便接本地模型),没填就不带鉴权头。

API Key 按服务商预设分开保存(`ai_api_key.<预设 id>`),调用时用当前预设的 Key;连接测试用正在编辑的那个预设的 Key。

### 2.2 Gemini 翻译规则(`ai/GeminiNative.kt`)

请求:

- `system` 消息 → `systemInstruction`,多条用空行拼起来。
- `user` 消息 → `role: "user"`。文字变 `text` part;`data:` 开头的图片变 `inlineData {mimeType, data}`。不是 `data:` 的图片 URL 会被丢掉(Kilo 只发 data URL)。
- `assistant` 消息 → `role: "model"`。`tool_calls` 变 `functionCall {id, name, args}`,并带回上一轮存下的 `thoughtSignature`。
- `tool` 消息(工具结果)→ `role: "user"` 里的 `functionResponse {id, name, response}`。`name` 按 `tool_call_id` 找回来;结果不是 JSON 对象时包成 `{"result": …}`。
- 相邻同角色的消息合并成一条。
- 工具 → `tools[0].functionDeclarations`,参数 schema 放在 `parametersJsonSchema`。
- 模型名以 `gemini-3` 或 `gemini-4` 开头时加 `generationConfig.thinkingConfig.thinkingLevel = "low"`。原因:这两代默认按 high 思考,一张照片要几十秒,记录这种短任务用 low 就够。其他模型不设,用模型自己的默认值。

回复:

- 只看 `candidates[0].content.parts`。标了 `thought: true` 的思考文字丢掉,其余 `text` 拼起来作为回复正文。
- `functionCall` → `tool_calls`。Gemini 没给 id 时编一个 `gemini-call-{序号}`,回传时不带这个编出来的 id。
- `thoughtSignature` 存在 `tool_calls[].extra_content.google.thought_signature`,下一轮原样带回。Gemini 3 以后的模型调用工具要求带回签名。
- 请求失败时保留 Google 原始的错误内容(格式 `{"error":{"message":…}}`,和 OpenAI 的一样,报错文案能直接读出来)。

### 2.3 Anthropic 翻译规则(`ai/AnthropicNative.kt`)

请求:

- `system` 消息 → 顶层 `system` 字段。
- `user` 文字 → `text` 块;`data:` 图片 → `image` 块(`source.type: base64`);其他图片 URL → `source.type: url`。
- `assistant` 消息:如果这一轮是 Claude 回的,直接用保存下来的原始 content 块原样回放(包括 thinking 块和备用模型留下的块,顺序不变);否则按 `text` + `tool_use` 重建。
- `tool` 消息 → user 消息里的 `tool_result` 块。结果 JSON 里有 `error` 时加 `is_error: true`,让 Claude 知道工具失败了。
- 相邻同角色合并,所以一轮里多个工具结果会合在同一条 user 消息里。
- 工具 → `{name, description, input_schema}`。
- `max_tokens` 固定 16000。不设 thinking 参数,用模型默认。
- **effort**:模型名匹配 `claude-(fable|mythos|opus-5|opus-4-[5-8]|sonnet-5|sonnet-4-6|haiku-5)` 时加 `output_config.effort: "low"`。更老的模型不认这个参数,不加。
- **服务端备用模型**:模型正好是 `claude-fable-5-2`、`claude-fable-5-1`、`claude-opus-5-5`、`claude-opus-5`、`claude-sonnet-5-5` 之一,**并且**地址是官方 `https://api.anthropic.com` 时,加 `fallbacks: "default"` 和请求头 `anthropic-beta: server-side-fallback-2026-07-01`。安全分类器拒绝时,API 会自己换一个备用模型重跑。走代理时不加,因为代理不一定支持。

回复:

- 所有 `text` 块拼成回复正文;`tool_use` 块 → `tool_calls`(参数是 `input` 序列化后的 JSON 字符串)。
- `stop_reason` 是 `refusal` 或 `max_tokens` 时**丢掉所有工具调用**,因为参数可能被截断了,不能执行。`refusal` 且没有文字时,正文填「模型拒绝了这个请求。」。
- 有工具调用时,把原始 content 块整个存进 `extra_content.anthropic.content`,下一轮原样回放。

### 2.4 超时和报错

- 超时:建立连接 15 秒,两次收到数据之间最长 90 秒,整个请求 120 秒。最早没设读超时,OkHttp 默认 10 秒就断,Gemini 看图经常超时(beta.1 的问题)。
- 返回非 2xx:报错文案是 `HTTP {状态码} · {error.message}`;读不到 `error.message` 时取原始回复的前 160 个字。
- 401 / 403 / 404 算配置问题(Key、地址或模型名不对),界面会引导去 AI 设置。
- 网络异常:显示异常信息,没有信息时显示「网络错误」。

---

## 3. A:识别食物

### 3.1 流程

```
拍照 / 选图                                  输入文字描述
  │ PhotoCompressor:按 EXIF 转正,              │
  │ 长边缩到 1280 px,JPEG 质量 85               │
  ▼                                            ▼
FoodAi.fromPhoto(照片, 补充说明)            FoodAi.fromText(描述)
  └──────────────┬─────────────────────────────┘
                 ▼  system = 识别 prompt;user = 照片或文字;tools = [record_foods]
          client.complete()   只发 1 次请求,不循环
                 ▼
          读 record_foods 的参数;模型没调用工具时,退而解析回复正文里的 JSON
                 ▼
          FoodPrompt.parse() → FoodAi.toDrafts():和食物库匹配
                 ▼
          确认页:改克数、删除、手动编辑、让 AI 更正
                 ▼  点「确认」
          DiaryRepository.addEntries()
          来源记为「拍照识别」或「文字描述」;照片按「保存照片」设置决定存不存
```

### 3.2 System prompt

```text
你是饮食记录助手。识别用户文字或照片里吃了、喝了的每一种食物,估算份量和营养,然后调用 record_foods 工具返回。
规则:
1. 每种食物单独一项;成品菜作为一项(如"宫保鸡丁"),不要拆成原料。名称用简体中文常用叫法。
2. grams 是可食部分的重量,饮品填毫升数。按中国家庭常见份量估算,例如一碗米饭约 150–200 g,一个鸡蛋约 50 g。
3. kcal、protein_g、carbs_g、fat_g 是这一份的总量,不是每 100 g。
4. amount 用自然说法描述份量,如"1 碗""2 个""中杯"。
5. 看不清、份量拿不准或油量难判断时,把 confidence 调低(0–1)。
6. 用户提到早餐、午餐、晚餐或加餐时填写 meal。
只调用工具,不要输出其他文字。
```

### 3.3 User 消息

- **文字**:用户输入的描述原文(去掉首尾空白),直接作为字符串发送。
- **照片**:两段内容。文字段固定为「这是我这一餐的照片。」;拍照时打开了文字补充,后面接「补充:{说明}」。图片段是 `data:image/jpeg;base64,…`。

### 3.4 工具 `record_foods`

描述:「记录识别出的食物及其份量和营养」。

| 字段 | 类型 | 必填 | 描述(原文) |
|---|---|---|---|
| `items[]` | array | 是 | |
| `items[].name` | string | 是 | 食物名称 |
| `items[].amount` | string | | 自然份量描述 |
| `items[].grams` | number | 是 | 可食部分克数,饮品为毫升 |
| `items[].kcal` | number | 是 | 这一份的千卡 |
| `items[].protein_g` | number | 是 | 这一份的蛋白质克数 |
| `items[].carbs_g` | number | 是 | 这一份的碳水克数 |
| `items[].fat_g` | number | 是 | 这一份的脂肪克数 |
| `items[].confidence` | number | | 0 到 1 |
| `meal` | string | | 枚举 `BREAKFAST` / `LUNCH` / `DINNER` / `SNACK` |

<details>
<summary>文字识别的完整请求体(OpenAI 兼容格式)</summary>

```json
{
  "model": "MODEL",
  "messages": [
    {
      "role": "system",
      "content": "你是饮食记录助手。识别用户文字或照片里吃了、喝了的每一种食物,估算份量和营养,然后调用 record_foods 工具返回。\n规则:\n1. 每种食物单独一项;成品菜作为一项(如\"宫保鸡丁\"),不要拆成原料。名称用简体中文常用叫法。\n2. grams 是可食部分的重量,饮品填毫升数。按中国家庭常见份量估算,例如一碗米饭约 150–200 g,一个鸡蛋约 50 g。\n3. kcal、protein_g、carbs_g、fat_g 是这一份的总量,不是每 100 g。\n4. amount 用自然说法描述份量,如\"1 碗\"\"2 个\"\"中杯\"。\n5. 看不清、份量拿不准或油量难判断时,把 confidence 调低(0–1)。\n6. 用户提到早餐、午餐、晚餐或加餐时填写 meal。\n只调用工具,不要输出其他文字。"
    },
    {
      "role": "user",
      "content": "早饭一碗豆浆两根油条"
    }
  ],
  "tools": [
    {
      "type": "function",
      "function": {
        "name": "record_foods",
        "description": "记录识别出的食物及其份量和营养",
        "parameters": {
          "type": "object",
          "properties": {
            "items": {
              "type": "array",
              "items": {
                "type": "object",
                "properties": {
                  "name": {
                    "type": "string",
                    "description": "食物名称"
                  },
                  "amount": {
                    "type": "string",
                    "description": "自然份量描述"
                  },
                  "grams": {
                    "type": "number",
                    "description": "可食部分克数,饮品为毫升"
                  },
                  "kcal": {
                    "type": "number",
                    "description": "这一份的千卡"
                  },
                  "protein_g": {
                    "type": "number",
                    "description": "这一份的蛋白质克数"
                  },
                  "carbs_g": {
                    "type": "number",
                    "description": "这一份的碳水克数"
                  },
                  "fat_g": {
                    "type": "number",
                    "description": "这一份的脂肪克数"
                  },
                  "confidence": {
                    "type": "number",
                    "description": "0 到 1"
                  }
                },
                "required": [
                  "name",
                  "grams",
                  "kcal",
                  "protein_g",
                  "carbs_g",
                  "fat_g"
                ]
              }
            },
            "meal": {
              "type": "string",
              "enum": [
                "BREAKFAST",
                "LUNCH",
                "DINNER",
                "SNACK"
              ]
            }
          },
          "required": [
            "items"
          ]
        }
      }
    }
  ]
}
```

</details>

没有设 `tool_choice`,模型调不调工具靠 prompt 最后一句「只调用工具,不要输出其他文字」。

### 3.5 解析和容错(`FoodPrompt.parse`)

- 先读 `record_foods` 的参数;模型没调用工具,就读回复正文。
- 去掉 ```` ```json ```` 包裹,从第一个 `{` 或 `[` 开始解析。`{"items": […], "meal": …}` 和直接一个数组都接受。
- 没有 `name` 的项丢掉。数字写成字符串也行,`"180"`、`"180g"` 都取前面的数字。
- `confidence` 限制在 0–1;`meal` 不分大小写匹配那四个值,其他值忽略。
- `grams` 缺失或 ≤ 0 时按 100 g 算。

### 3.6 和食物库匹配(`FoodAi.toDrafts`)

同一种食物每次得到一样的数字,所以食物库里有的就用食物库的营养数据:

- **食物库**:约 1,100 条,来自 `food-lib/`,打包在 `files/foods.json`,每次重新构建后 App 启动时自动同步(`FoodRepository.ensureSeeded`)。
- **怎么算匹配**(`FoodRepository.findForMatch`):全角括号先换成半角,然后依次找:
  1. 名称完全相同的;
  2. 别名完全相同的,例如「西红柿炒鸡蛋」→ 番茄炒蛋、「白米饭」→ 米饭;
  3. 库里叫「名字(…)」的,例如「鸡蛋」→ 鸡蛋(水煮),有多个时取最常吃的那个。

  每一步都是自己添加的食物优先。「咖啡」「猪肉」这类热量差别很大的笼统说法故意不设别名,交给模型估算。
- **匹配上(库内)**:名字换成库里的名字,营养按库里的每 100 g 数值 × 模型给的克数重新算,模型给的营养数字不用。确认页卡片上显示这个食物的图片。
- **没匹配上(估算)**:用模型给的这一份的营养,改克数时按比例缩放。
- **确认页标签**:`confidence` < 0.6 显示「份量待确认」;其余估算项显示「估算」;库内的不显示标签。
- **餐次**:模型给了 `meal` 就用,没给就保持页面当前选的餐次。

### 3.7 确认页 AI 更正(`FoodAi.revise`)

用户在确认页底部「哪里不对?告诉 AI」输入一句更正。Kilo 把照片(或原来的文字描述)、当前列表和更正一起重新发一次识别请求。system prompt 和工具不变,模型的结果**替换整个列表**。

user 消息由 `FoodPrompt.revision()` 生成。下面是文字识别时的样子(示例数据):

```
我吃了:一碗米饭一份宫保鸡丁

之前识别出的结果:
- 米饭(1 碗) 180 g,209 千卡
- 宫保鸡丁(1 份) 200 g,380 千卡

我的更正:米饭只吃了半碗

请按更正重新给出这一餐完整的食物列表;更正没提到的食物保持原样。
```

拍照识别时没有「我吃了:」那段,文字段以「这是我这一餐的照片。」开头,空一行后接下面的内容,同时再附上那张照片:

```
之前识别出的结果:
- 米饭(1 碗) 180 g,209 千卡
- 宫保鸡丁(1 份) 200 g,380 千卡

我的更正:米饭只吃了半碗

请按更正重新给出这一餐完整的食物列表;更正没提到的食物保持原样。
```

说明:

- 「之前识别出的结果」是确认页上当前的列表,包括用户手动改过的克数。
- 新结果会重新走 3.5 解析和 3.6 匹配。用户手改过的项能不能保住,取决于模型是否照做「更正没提到的食物保持原样」。

### 3.8 确认页手动编辑(不调用 AI)

点开一张卡片可以直接改名称、克数和营养。改过的项变成「估算」,`confidence` 清空(不再显示「份量待确认」);改了名字就和食物库断开关联。

### 3.9 失败文案

| 情况 | 显示 | 引导去 AI 设置 |
|---|---|---|
| 没填好模型配置 | 还没有设置模型 | 是 |
| 请求返回非 2xx | `HTTP 401 · …`(见 2.4) | 401 / 403 / 404 时是 |
| 网络异常 | 异常信息,或「网络错误」 | 否 |
| 回复解析不出来 | 没能读懂模型的回复 | 否 |
| 解析出的列表是空的 | 没有识别到食物 | 否 |

失败卡片上有「复制」按钮,可以把报错原文复制出来。

---

## 4. B:AI 对话

### 4.1 发一条消息的流程(`ChatViewModel.send`)

```
1. 保存用户消息;带了照片的话,按「保存照片」设置决定存不存
2. 取最近 12 条已完成的消息作为历史(见 4.4)
3. 插入一条「进行中」的助手消息,工具生成的卡片都挂在它下面
4. 配置没填好 → 直接回复「还没有设置模型，先到「我的 → AI 设置」填好 Base URL、模型和 API Key。」
5. ChatAgent.run(system prompt, 历史, 本条消息, 9 个工具)
6. 结果写回助手消息
```

### 4.2 Agent 循环(`ChatAgent.run`)

```
messages = [system] + 历史 + [本条 user 消息]
最多循环 5 次:
    发送 {model, messages, tools}
    ├─ 请求失败              → 结束,显示报错
    ├─ 回复里没有 tool_calls → 结束,这次的文字就是回复(为空时用之前某轮出现过的文字)
    └─ 有 tool_calls         → 把这条助手消息(含 tool_calls)加进 messages
                               逐个执行工具,每个结果作为 {"role":"tool","tool_call_id":…,"content":…} 加进去
                               工具执行抛异常时,结果写成 {"error": "…"},循环继续
5 次用完还在调工具 → 结束,回复用最后一次出现的文字
```

收尾:

- 最终文字为空时,有卡片就显示「请确认下面的记录。」,没有卡片就显示「好的。」。
- 失败时,401 / 403 / 404 显示「模型连接失败：{报错}。请检查 AI 设置。」,其他显示「出错了：{报错}」。报错气泡上有「复制」按钮。

### 4.3 System prompt

每发一条消息重新拼一次。同一次发送内的 5 轮循环用的是同一份:

```
{对话规则}

当前时间:{YYYY-MM-DD}({周几}){HH:mm}

今日数据:
{今日数据}

体重:
{体重趋势}
```

#### 对话规则(原文)

```text
你是 Kilo 的饮食、训练和身体记录助手。用户会用文字、照片或语音转写的文字告诉你吃了什么、喝了多少水、体重多少、练了什么,或者问饮食、训练和体重情况。
规则:
1. 要记录时调用工具:吃的喝的用 log_food(照片里的食物也是),喝水用 log_water,体重和体脂用 log_weight。一句话里有多样东西时一起记。
2. 记录不会马上写入,用户要在卡片上确认。工具返回 pending_confirmation 时,用一句话说明已生成记录、请确认,不要把卡片内容再列一遍;返回 recorded 表示已自动记录。
3. log_food 的估算:每种食物单独一项,成品菜作为一项;grams 是可食部分重量(饮品填毫升);kcal、protein_g、carbs_g、fat_g 是这一份的总量;按中国家庭常见份量估算;拿不准时调低 confidence。用户没说餐次时按当前时间推断。
4. 回答「还能吃多少」「下一餐吃什么」这类问题用下面的今日数据;问其他日期调用 get_day_summary,问体重变化调用 get_weight_trend。
5. 训练:用户说练完了什么时用 log_workout 记下每个动作和每组(重量、次数,计时动作用秒,有氧用分钟);问训练记录、某个动作的进步或下次该用多重时用 get_workouts;问今天练什么、计划是什么用 get_training_plan;要按目标定计划时先问清每周几次、器械和经验,再用 create_training_plan,动作名用动作库里的中文名。
6. 回复用简体中文,简短,一般 1–3 句,数字带单位。
7. 不做医疗诊断。用户想把热量降到很低(女性每天低于 1200 千卡、男性低于 1500 千卡)、想快速减重或流露出进食障碍迹象时,温和提醒,建议咨询医生或营养师。
```

#### 今日数据(`ChatContext.daySummary`)

模板如下,右侧注释说明这一行什么时候出现。`get_day_summary` 工具查别的日期时返回的也是这段文字(不过只有今天才有「今日计划训练」和「还没记录的餐次建议」)。

```
日期:{YYYY-MM-DD}({周几})
每日预算 {预算} 千卡;蛋白质 {p} g,碳水 {c} g,脂肪 {f} g          ← 设置了目标时
已吃 {千卡} 千卡(蛋白质 {p} g,碳水 {c} g,脂肪 {f} g)
今日计划训练:{训练日} · {部位},{n} 个动作                         ← 今天、今天还没有训练记录、且计划里今天要练
运动:步数 {步数},训练 {名称} {分钟} 分钟 {千卡} 千卡,运动加回预算 {X} 千卡
                                                                  ← 有活动数据或训练记录时;步数、训练两段各自有数据才出现
还可以吃 {预算 − 已吃 + 运动加回} 千卡                               ← 设置了目标时
已记录:{餐次} {千卡} 千卡:{食物}({份量}) {千卡} 千卡,…;{下一餐}…    ← 没有记录时是「已记录:无」
饮水 {已喝} / {目标} ml
还没记录的餐次建议:{餐次} {千卡} 千卡(蛋白质 {p} g,碳水 {c} g,脂肪 {f} g);…   ← 只有今天
```

「运动加回预算」和今日页用同一个算法(`ActivityEnergy.compute`),所以今天的「还可以吃」和今日页圆环上的数字一致。份量优先用识别时的自然说法(如「1 碗」),没有就写克数。

#### 体重趋势(`ChatContext.weightTrend`)

```
最新 {kg} kg({M月D日} {HH:mm})
7 日平均 {kg} kg
本周变化 {±kg} kg
近 4 周速率 {±kg} kg/周
目标体重 {kg} kg
最近记录:{YYYY-MM-DD} {kg},…        ← 每天取一个值,最多 10 天
```

算不出来的行(数据不够)不出现;没有记录时只有一句「近 30 天没有体重记录」。

### 4.4 历史消息

- 取本条消息之前最近 12 条**已完成**的消息。出错的消息不进历史。开头如果是助手消息就跳过,保证从用户消息开始。
- 历史全部是纯文字:
  - 之前发过的照片不再发送,用户消息后面加「 [附了一张照片]」。
  - 之前轮次的工具调用和工具结果也不回传,只留最终回复。
  - 每条助手消息后面附上它生成的每张卡片的摘要和**当前状态**,模型由此知道哪些已经记上了。例如:

```
已生成午餐记录,请确认。
[记录卡片] 午餐 2 项 589 千卡,已记录，已计入今日数据
```

| 卡片状态 | 附加的文字 |
|---|---|
| 已确认 | 已记录，已计入今日数据 |
| 待确认 | 待用户确认，尚未计入 |
| 已撤销 | 已撤销，不计入 |
| 已取消 | 已取消，不计入 |

| 卡片类型 | 摘要格式 |
|---|---|
| 饮食 | `{餐次} {n} 项 {千卡} 千卡` |
| 饮水 | `饮水 {ml} ml` |
| 体重 | `体重 {kg} kg` |
| 训练 | `训练 {n} 个动作 {m} 组` |
| 计划 | `计划「{名称}」{n} 个训练日` |

### 4.5 本条用户消息

- 只有文字:直接发字符串。
- 带照片:文字段 + 图片段(`data:image/jpeg;base64,…`)。只发照片不打字时,文字段是「这是我这一餐的照片，帮我记录。」。照片和识别食物一样先压缩(长边 1280 px,JPEG 质量 85)。

### 4.6 九个工具

工具描述是模型决定调用哪个工具的主要依据,下表「描述」一列是原文。完整 JSON 见附录 A。

| 工具 | 描述(原文) | 参数(* 为必填) | 程序里的检查和默认值 | 结果 |
|---|---|---|---|---|
| `log_food` | 记录吃了、喝了的食物(含饮品和照片里的食物)。生成待用户确认的记录卡片。 | `items[]`*(字段同 `record_foods`)、`meal`、`date` | 日期最近 30 天内;没给餐次按当前时间推断;同样做食物库匹配(3.6) | 卡片 |
| `log_water` | 记录喝水量(白水)。生成待用户确认的记录卡片。 | `ml`*、`date` | 10–5000 ml;最近 30 天内 | 卡片 |
| `log_weight` | 记录体重,可带体脂率;用户说的是以前某天的体重时填 date。生成待用户确认的记录卡片。 | `kg`*、`body_fat_pct`、`date` | 20–300 kg;体脂率超出 2–70% 时忽略;最近一年内;补记以前某天时,时间取确认那一刻的时分 | 卡片 |
| `get_day_summary` | 查询某一天的热量、三大营养素、各餐记录和饮水。 | `date`* | 最近一年内 | 4.3 的「今日数据」格式 |
| `get_weight_trend` | 查询最近的体重记录、7 日平均、每周变化和目标。 | `days`(默认 30) | 限制在 7–365 天 | 4.3 的「体重趋势」格式 |
| `log_workout` | 记录一次已经做完的力量或有氧训练。生成待用户确认的记录卡片。 | `exercises[]`*(`name`*、`sets[]`*:`kg` `reps` `sec` `minutes`)、`date`、`name`、`start_time`、`minutes` | 最近 30 天内;超出范围的值丢掉(kg 0–500、次数 1–200、秒 1–7200、分钟 0.5–300);每组至少要有次数、秒或分钟之一;动作名到动作库里找;没给时长按「组数 × 3 分钟」估,限制在 15–120;没给名称用「训练」 | 卡片,**总要用户确认** |
| `get_workouts` | 查询最近的训练记录;给出 exercise 时查这个动作的历史、估算 1RM 和下次计划。 | `days`(默认 14)、`exercise` | 1–365 天 | 文字:次数、总容量、近 4 周每周次数、最近 15 次明细;查单个动作时:估算 1RM、最大重量、最近 5 次、下次计划和原因 |
| `get_training_plan` | 查询当前训练计划、每个训练日的动作和今天该练什么。 | 无 | | 文字:计划名、模式、每个训练日的动作和组次、今天练什么或休息 |
| `create_training_plan` | 按用户的目标、每周次数和器械生成一个训练计划。生成待用户确认的卡片,确认后成为当前计划。 | `routines[]`*(`name`、`focus`、`exercises[]`:`name` `sets` `reps_min` `reps_max` `sec` `rest_sec` `weight_kg`)、`name`、`mode`、`per_week`、`progression`、`days` | 组数 1–10(默认 3)、次数 1–100、秒 5–3600、休息 0–600(默认 0);`mode` 不是 `week` 一律按轮换;每周次数 1–7(没给时:按星期模式取 `days` 的个数,否则 3);进阶方式默认 `DOUBLE`;没给名称用「AI 计划」 | 卡片,**总要用户确认** |

参数读取比较宽松(`ChatToolArgs`):

- 数字写成字符串也行(`"72.4kg"` 取 72.4)。
- 日期接受 `YYYY-MM-DD`(只看前 10 个字符)、`today` / `今天`、`yesterday` / `昨天`;不填就是今天。未来日期和超出范围的日期返回错误。

工具结果(作为 `tool` 消息回给模型)有三种格式:

| 类型 | 格式 | 例子 |
|---|---|---|
| 记录类 | `{"status": …, "card": …}` | `{"status":"pending_confirmation","card":"午餐 2 项,共 589 千卡"}`;自动记录时 `status` 是 `recorded` |
| 查询类 | `{"result": "多行文字"}` | |
| 出错 | `{"error": "…"}` | 「ml 需要在 10 到 5000 之间」「日期只能是最近 30 天内」「体重需要在 20 到 300 kg 之间」「日期只能是最近一年内,且不能是未来」「日期格式应为 YYYY-MM-DD,且不能是未来」「items 格式不对」「没有食物」「没有动作或组」「计划里没有训练日」「没有这个工具:{名称}」 |

模型看到 error 后可以改参数重试(还在 5 轮以内的话)。

### 4.7 卡片、确认和自动记录

记录类工具**不直接写数据**,而是调 `ChatRepository.propose()` 生成一张卡片(`AiAction`,状态「待确认」),挂在这条助手消息下面。

「AI 设置 → 记录确认」有两个选项:

| 工具 | 每次确认 | 高置信度自动 |
|---|---|---|
| `log_water`、`log_weight` | 卡片 | 直接记录 |
| `log_food` | 卡片 | 每一项的 `confidence` 都 ≥ 0.75 才直接记录;有一项没给 `confidence` 就算不确定 |
| `log_workout`、`create_training_plan` | 卡片 | 卡片 |

卡片上能做的事:

- **待确认时**:饮食卡片可以改每项的克数(1–3000 g,改了以后份量说法和 `confidence` 清空)、删掉某项(删光等于取消)、改餐次。`confidence` < 0.6 的项显示「份量待确认」。
- **确认**:写进对应的数据。饮食 → 饮食记录(来源「AI 对话」,不带照片);饮水 → 饮水记录;体重 → 身体数据;训练 → 训练记录;计划 → 设为当前计划,原来的计划记下来供撤销。
- **撤销**(已确认的卡片):删掉确认时写入的那几条记录;撤销计划会恢复原来的计划。
- **取消**(待确认的卡片):只改状态,不写数据。

### 4.8 例子:一次带工具的往返

用户说「早上称了 72.4」,第二次请求时 messages 是这样(OpenAI 兼容格式,省略了 system 内容和 tools):

```json
{
  "model": "MODEL",
  "messages": [
    {
      "role": "system",
      "content": "<RULES + 当前时间 + 今日数据 + 体重>"
    },
    {
      "role": "user",
      "content": "早上称了 72.4"
    },
    {
      "role": "assistant",
      "content": null,
      "tool_calls": [
        {
          "id": "call_1",
          "type": "function",
          "function": {
            "name": "log_weight",
            "arguments": "{\"kg\":72.4}"
          }
        }
      ]
    },
    {
      "role": "tool",
      "tool_call_id": "call_1",
      "content": "{\"status\":\"pending_confirmation\",\"card\":\"体重 72.4 kg\"}"
    }
  ]
}
```

模型这一次会用一句话回复,例如「已生成体重记录,请在卡片上确认。」,没有 `tool_calls`,循环结束。

<details>
<summary>同一请求翻译成 Gemini 原生格式</summary>

```json
{
  "systemInstruction": {
    "parts": [
      {
        "text": "<RULES + 当前时间 + 今日数据 + 体重>"
      }
    ]
  },
  "contents": [
    {
      "role": "user",
      "parts": [
        {
          "text": "早上称了 72.4"
        }
      ]
    },
    {
      "role": "model",
      "parts": [
        {
          "functionCall": {
            "id": "call_1",
            "name": "log_weight",
            "args": {
              "kg": 72.4
            }
          }
        }
      ]
    },
    {
      "role": "user",
      "parts": [
        {
          "functionResponse": {
            "id": "call_1",
            "name": "log_weight",
            "response": {
              "status": "pending_confirmation",
              "card": "体重 72.4 kg"
            }
          }
        }
      ]
    }
  ]
}
```

</details>

<details>
<summary>同一请求翻译成 Anthropic 原生格式</summary>

```json
{
  "model": "MODEL",
  "max_tokens": 16000,
  "system": "<RULES + 当前时间 + 今日数据 + 体重>",
  "messages": [
    {
      "role": "user",
      "content": [
        {
          "type": "text",
          "text": "早上称了 72.4"
        }
      ]
    },
    {
      "role": "assistant",
      "content": [
        {
          "type": "tool_use",
          "id": "call_1",
          "name": "log_weight",
          "input": {
            "kg": 72.4
          }
        }
      ]
    },
    {
      "role": "user",
      "content": [
        {
          "type": "tool_result",
          "tool_use_id": "call_1",
          "content": "{\"status\":\"pending_confirmation\",\"card\":\"体重 72.4 kg\"}"
        }
      ]
    }
  ]
}
```

</details>

---

## 5. C:每日一句

- **什么时候请求**:今日页看的是今天、并且「我的 → 每日一句」开着时。下面任一项变了才重新请求,停 1.5 秒没有新变化再发:日期、已记录的餐次、已吃热量每跨 200 千卡、运动消耗每跨 200 千卡、是否已训练、饮水是否达标、是否已称重。
- **缓存**:设置表里只存一条 `tip.cache`(上面那些项拼成的 key + 提示语)。key 没变就直接用缓存,不发请求。
- **失败**:请求失败或回复为空时,显示今天上一次的提示;今天还没有过就不显示卡片。
- **不带工具**,只有一条 system 和一条 user。点提示卡片跳到 AI 页。

System prompt(原文):

```text
你是健身与饮食记录应用 Kilo 里的助手。根据用户今天到目前为止的数据,给出一句中文提示,不超过 30 个字,只说此刻最有用的一件事,比如蛋白质还差多少、下一餐怎么吃、该喝水了、训练后怎么补充。数字和单位照用户的数据写。不要寒暄、不要列表、不要引号、不要表情。
```

User 消息(示例数字):

```
现在 12:30
热量预算 1,800 千卡,已吃 620 千卡,运动消耗 150 千卡,还可以吃 1,330 千卡
蛋白质 42/120 g,碳水 80/200 g,脂肪 20/55 g
已记录的餐:早餐
饮水 750/2,000 ml
今天计划训练:推 · 胸 肩 三头,还没练
今天已称重
```

「还可以吃」= 预算 − 已吃 + 运动消耗,和今日页一致。热量单位跟随设置(千卡或千焦)。

回复的处理(`DailyTipPrompt.clean`):只取第一行非空文字,去掉首尾的引号(`"` `“` `”` `「` `」` `'`),超过 60 个字截断加「…」。

---

## 6. D:连接测试

依次发两个请求,同样按服务商翻译:

1. **工具探测**。请求失败 →「连接」不通过,后两项跳过。请求成功 →「连接」通过;模型调用了 `record_ping` 则「工具」通过,否则显示「模型没有调用工具」。

```json
{
  "model": "MODEL",
  "messages": [
    {
      "role": "user",
      "content": "调用 record_ping 工具,参数 value 为 42。不要回复其他内容。"
    }
  ],
  "tools": [
    {
      "type": "function",
      "function": {
        "name": "record_ping",
        "description": "Records a number for a connection test.",
        "parameters": {
          "type": "object",
          "properties": {
            "value": {
              "type": "integer"
            }
          },
          "required": [
            "value"
          ]
        }
      }
    }
  ]
}
```

2. **看图探测**。发一张 32×32 的纯红 PNG。回复有文字就算通过,**不检查**答的是不是红色。

```json
{
  "model": "MODEL",
  "messages": [
    {
      "role": "user",
      "content": [
        {
          "type": "text",
          "text": "这张图片是什么颜色?只回答颜色。"
        },
        {
          "type": "image_url",
          "image_url": {
            "url": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAIAAAD8GO2jAAAAKklEQVR42mN4amlKU8QwasGoBaMWjFowasGoBaMWjFowasGoBaMWDBULAG4PTEzizTiCAAAAAElFTkSuQmCC"
          }
        }
      ]
    }
  ]
}
```

---

## 7. 现在的局限

读代码时注意到的,供以后改进参考:

1. **识别不强制调用工具**:没设 `tool_choice`,靠 prompt 约束。模型用文字回 JSON 也能解析;回一段纯文字就会报「没能读懂模型的回复」。
2. **对话历史只有文字**:之前轮次的照片、工具调用和工具结果都不回传,只留最终回复和卡片摘要。追问「刚才那张照片里……」时,模型看不到照片。
3. **同一次发送内今日数据不刷新**:工具自动记录后,同一次发送剩下的几轮里,system prompt 里的「今日数据」还是记录前的数字。
4. **拍照的 AI 更正不带文字补充**:拍照时写的补充说明不会随更正一起重发。
5. **对话里的照片不进饮食记录**:对话生成的饮食记录不带照片。
6. **没有流式输出和 prompt 缓存**:每次都等完整回复。对话的 system prompt 每次都完整发送。

---

## 8. 代码索引

| 文件 | 内容 |
|---|---|
| `ai/AiConfig.kt` | 服务商枚举、`AiConfig`、`isComplete`、记录确认方式 |
| `ai/AiPresets.kt` | 服务商预设(默认地址、模型) |
| `ai/OpenAiCompatibleClient.kt` | HTTP 客户端、超时、按服务商分流、回复解析、连接测试 |
| `ai/GeminiNative.kt` | chat-completions ↔ Gemini generateContent |
| `ai/AnthropicNative.kt` | chat-completions ↔ Anthropic Messages |
| `ai/FoodAi.kt` | 识别 prompt、`record_foods` 工具、更正模板、解析、食物库匹配 |
| `ai/ChatAgent.kt` | 对话的工具调用循环 |
| `ai/ChatContext.kt` | 对话规则、今日数据、体重趋势 |
| `ai/ChatTools.kt` | 9 个工具的定义和执行 |
| `ai/TrainingQueries.kt` | 训练记录和计划查询的文字 |
| `ai/DailyTip.kt` | 每日一句的 prompt、缓存 |
| `ui/food/FoodFlowViewModel.kt` | 记一餐的流程、确认页 |
| `ui/chat/ChatViewModel.kt` | 发消息、历史、本条消息 |
| `data/ChatRepository.kt` | 消息和卡片的存储、确认、撤销 |
| `androidMain/…/data/AndroidPhotos.kt` | 照片压缩 |

---

## 附录 A:对话工具完整定义

<details>
<summary>ChatTools.definitions(9 个工具)</summary>

```json
[
  {
    "type": "function",
    "function": {
      "name": "log_food",
      "description": "记录吃了、喝了的食物(含饮品和照片里的食物)。生成待用户确认的记录卡片。",
      "parameters": {
        "type": "object",
        "properties": {
          "items": {
            "type": "array",
            "items": {
              "type": "object",
              "properties": {
                "name": {
                  "type": "string",
                  "description": "食物名称"
                },
                "amount": {
                  "type": "string",
                  "description": "自然份量描述"
                },
                "grams": {
                  "type": "number",
                  "description": "可食部分克数,饮品为毫升"
                },
                "kcal": {
                  "type": "number",
                  "description": "这一份的千卡"
                },
                "protein_g": {
                  "type": "number",
                  "description": "这一份的蛋白质克数"
                },
                "carbs_g": {
                  "type": "number",
                  "description": "这一份的碳水克数"
                },
                "fat_g": {
                  "type": "number",
                  "description": "这一份的脂肪克数"
                },
                "confidence": {
                  "type": "number",
                  "description": "0 到 1"
                }
              },
              "required": [
                "name",
                "grams",
                "kcal",
                "protein_g",
                "carbs_g",
                "fat_g"
              ]
            }
          },
          "meal": {
            "type": "string",
            "enum": [
              "BREAKFAST",
              "LUNCH",
              "DINNER",
              "SNACK"
            ]
          },
          "date": {
            "type": "string",
            "description": "日期 YYYY-MM-DD,默认今天"
          }
        },
        "required": [
          "items"
        ]
      }
    }
  },
  {
    "type": "function",
    "function": {
      "name": "log_water",
      "description": "记录喝水量(白水)。生成待用户确认的记录卡片。",
      "parameters": {
        "type": "object",
        "properties": {
          "ml": {
            "type": "integer",
            "description": "毫升"
          },
          "date": {
            "type": "string",
            "description": "日期 YYYY-MM-DD,默认今天"
          }
        },
        "required": [
          "ml"
        ]
      }
    }
  },
  {
    "type": "function",
    "function": {
      "name": "log_weight",
      "description": "记录体重,可带体脂率;用户说的是以前某天的体重时填 date。生成待用户确认的记录卡片。",
      "parameters": {
        "type": "object",
        "properties": {
          "kg": {
            "type": "number",
            "description": "体重,千克"
          },
          "body_fat_pct": {
            "type": "number",
            "description": "体脂率,百分比"
          },
          "date": {
            "type": "string",
            "description": "日期 YYYY-MM-DD,默认今天"
          }
        },
        "required": [
          "kg"
        ]
      }
    }
  },
  {
    "type": "function",
    "function": {
      "name": "get_day_summary",
      "description": "查询某一天的热量、三大营养素、各餐记录和饮水。",
      "parameters": {
        "type": "object",
        "properties": {
          "date": {
            "type": "string",
            "description": "日期 YYYY-MM-DD"
          }
        },
        "required": [
          "date"
        ]
      }
    }
  },
  {
    "type": "function",
    "function": {
      "name": "get_weight_trend",
      "description": "查询最近的体重记录、7 日平均、每周变化和目标。",
      "parameters": {
        "type": "object",
        "properties": {
          "days": {
            "type": "integer",
            "description": "查询最近多少天,默认 30"
          }
        },
        "required": []
      }
    }
  },
  {
    "type": "function",
    "function": {
      "name": "log_workout",
      "description": "记录一次已经做完的力量或有氧训练。生成待用户确认的记录卡片。",
      "parameters": {
        "type": "object",
        "properties": {
          "date": {
            "type": "string",
            "description": "日期 YYYY-MM-DD,默认今天"
          },
          "name": {
            "type": "string",
            "description": "训练名称,如 推、腿、跑步"
          },
          "start_time": {
            "type": "string",
            "description": "开始时间 HH:MM"
          },
          "minutes": {
            "type": "integer",
            "description": "时长,分钟"
          },
          "exercises": {
            "type": "array",
            "items": {
              "type": "object",
              "properties": {
                "name": {
                  "type": "string",
                  "description": "动作中文名,如 杠铃卧推"
                },
                "sets": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "properties": {
                      "kg": {
                        "type": "number",
                        "description": "重量,自重动作不填"
                      },
                      "reps": {
                        "type": "integer"
                      },
                      "sec": {
                        "type": "integer",
                        "description": "计时动作的秒数"
                      },
                      "minutes": {
                        "type": "number",
                        "description": "有氧的分钟数"
                      }
                    }
                  }
                }
              },
              "required": [
                "name",
                "sets"
              ]
            }
          }
        },
        "required": [
          "exercises"
        ]
      }
    }
  },
  {
    "type": "function",
    "function": {
      "name": "get_workouts",
      "description": "查询最近的训练记录;给出 exercise 时查这个动作的历史、估算 1RM 和下次计划。",
      "parameters": {
        "type": "object",
        "properties": {
          "days": {
            "type": "integer",
            "description": "最近多少天,默认 14"
          },
          "exercise": {
            "type": "string",
            "description": "动作名,如 深蹲"
          }
        },
        "required": []
      }
    }
  },
  {
    "type": "function",
    "function": {
      "name": "get_training_plan",
      "description": "查询当前训练计划、每个训练日的动作和今天该练什么。",
      "parameters": {
        "type": "object",
        "properties": {},
        "required": []
      }
    }
  },
  {
    "type": "function",
    "function": {
      "name": "create_training_plan",
      "description": "按用户的目标、每周次数和器械生成一个训练计划。生成待用户确认的卡片,确认后成为当前计划。",
      "parameters": {
        "type": "object",
        "properties": {
          "name": {
            "type": "string"
          },
          "mode": {
            "type": "string",
            "description": "week 按星期固定,rotation 轮换",
            "enum": [
              "week",
              "rotation"
            ]
          },
          "per_week": {
            "type": "integer",
            "description": "每周训练次数"
          },
          "progression": {
            "type": "string",
            "description": "linear / double / triple / greyskull,默认 double"
          },
          "days": {
            "type": "object",
            "description": "week 模式:星期几(1=周一…7=周日)→ routines 的下标,如 {\"1\":0,\"3\":1}"
          },
          "routines": {
            "type": "array",
            "items": {
              "type": "object",
              "properties": {
                "name": {
                  "type": "string",
                  "description": "训练日名称,如 推"
                },
                "focus": {
                  "type": "string",
                  "description": "训练部位,如 胸 肩 三头"
                },
                "exercises": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "properties": {
                      "name": {
                        "type": "string",
                        "description": "动作中文名"
                      },
                      "sets": {
                        "type": "integer"
                      },
                      "reps_min": {
                        "type": "integer"
                      },
                      "reps_max": {
                        "type": "integer"
                      },
                      "sec": {
                        "type": "integer",
                        "description": "计时动作的秒数"
                      },
                      "rest_sec": {
                        "type": "integer"
                      },
                      "weight_kg": {
                        "type": "number"
                      }
                    }
                  }
                }
              }
            }
          }
        },
        "required": [
          "routines"
        ]
      }
    }
  }
]
```

</details>

## 附录 B:拍照识别在两种原生协议下的请求体

图片数据用 `AAAA` 代替。

<details>
<summary>Gemini(模型 gemini-4-hydrogen)</summary>

```json
{
  "systemInstruction": {
    "parts": [
      {
        "text": "你是饮食记录助手。识别用户文字或照片里吃了、喝了的每一种食物,估算份量和营养,然后调用 record_foods 工具返回。\n规则:\n1. 每种食物单独一项;成品菜作为一项(如\"宫保鸡丁\"),不要拆成原料。名称用简体中文常用叫法。\n2. grams 是可食部分的重量,饮品填毫升数。按中国家庭常见份量估算,例如一碗米饭约 150–200 g,一个鸡蛋约 50 g。\n3. kcal、protein_g、carbs_g、fat_g 是这一份的总量,不是每 100 g。\n4. amount 用自然说法描述份量,如\"1 碗\"\"2 个\"\"中杯\"。\n5. 看不清、份量拿不准或油量难判断时,把 confidence 调低(0–1)。\n6. 用户提到早餐、午餐、晚餐或加餐时填写 meal。\n只调用工具,不要输出其他文字。"
      }
    ]
  },
  "contents": [
    {
      "role": "user",
      "parts": [
        {
          "text": "这是我这一餐的照片。"
        },
        {
          "inlineData": {
            "mimeType": "image/jpeg",
            "data": "AAAA"
          }
        }
      ]
    }
  ],
  "tools": [
    {
      "functionDeclarations": [
        {
          "name": "record_foods",
          "description": "记录识别出的食物及其份量和营养",
          "parametersJsonSchema": {
            "type": "object",
            "properties": {
              "items": {
                "type": "array",
                "items": {
                  "type": "object",
                  "properties": {
                    "name": {
                      "type": "string",
                      "description": "食物名称"
                    },
                    "amount": {
                      "type": "string",
                      "description": "自然份量描述"
                    },
                    "grams": {
                      "type": "number",
                      "description": "可食部分克数,饮品为毫升"
                    },
                    "kcal": {
                      "type": "number",
                      "description": "这一份的千卡"
                    },
                    "protein_g": {
                      "type": "number",
                      "description": "这一份的蛋白质克数"
                    },
                    "carbs_g": {
                      "type": "number",
                      "description": "这一份的碳水克数"
                    },
                    "fat_g": {
                      "type": "number",
                      "description": "这一份的脂肪克数"
                    },
                    "confidence": {
                      "type": "number",
                      "description": "0 到 1"
                    }
                  },
                  "required": [
                    "name",
                    "grams",
                    "kcal",
                    "protein_g",
                    "carbs_g",
                    "fat_g"
                  ]
                }
              },
              "meal": {
                "type": "string",
                "enum": [
                  "BREAKFAST",
                  "LUNCH",
                  "DINNER",
                  "SNACK"
                ]
              }
            },
            "required": [
              "items"
            ]
          }
        }
      ]
    }
  ],
  "generationConfig": {
    "thinkingConfig": {
      "thinkingLevel": "low"
    }
  }
}
```

</details>

<details>
<summary>Anthropic(模型 claude-opus-5-5,官方地址)</summary>

另外带请求头 `anthropic-version: 2026-10-21`、`anthropic-beta: server-side-fallback-2026-07-01`。

```json
{
  "model": "claude-opus-5-5",
  "max_tokens": 16000,
  "system": "你是饮食记录助手。识别用户文字或照片里吃了、喝了的每一种食物,估算份量和营养,然后调用 record_foods 工具返回。\n规则:\n1. 每种食物单独一项;成品菜作为一项(如\"宫保鸡丁\"),不要拆成原料。名称用简体中文常用叫法。\n2. grams 是可食部分的重量,饮品填毫升数。按中国家庭常见份量估算,例如一碗米饭约 150–200 g,一个鸡蛋约 50 g。\n3. kcal、protein_g、carbs_g、fat_g 是这一份的总量,不是每 100 g。\n4. amount 用自然说法描述份量,如\"1 碗\"\"2 个\"\"中杯\"。\n5. 看不清、份量拿不准或油量难判断时,把 confidence 调低(0–1)。\n6. 用户提到早餐、午餐、晚餐或加餐时填写 meal。\n只调用工具,不要输出其他文字。",
  "messages": [
    {
      "role": "user",
      "content": [
        {
          "type": "text",
          "text": "这是我这一餐的照片。"
        },
        {
          "type": "image",
          "source": {
            "type": "base64",
            "media_type": "image/jpeg",
            "data": "AAAA"
          }
        }
      ]
    }
  ],
  "tools": [
    {
      "name": "record_foods",
      "description": "记录识别出的食物及其份量和营养",
      "input_schema": {
        "type": "object",
        "properties": {
          "items": {
            "type": "array",
            "items": {
              "type": "object",
              "properties": {
                "name": {
                  "type": "string",
                  "description": "食物名称"
                },
                "amount": {
                  "type": "string",
                  "description": "自然份量描述"
                },
                "grams": {
                  "type": "number",
                  "description": "可食部分克数,饮品为毫升"
                },
                "kcal": {
                  "type": "number",
                  "description": "这一份的千卡"
                },
                "protein_g": {
                  "type": "number",
                  "description": "这一份的蛋白质克数"
                },
                "carbs_g": {
                  "type": "number",
                  "description": "这一份的碳水克数"
                },
                "fat_g": {
                  "type": "number",
                  "description": "这一份的脂肪克数"
                },
                "confidence": {
                  "type": "number",
                  "description": "0 到 1"
                }
              },
              "required": [
                "name",
                "grams",
                "kcal",
                "protein_g",
                "carbs_g",
                "fat_g"
              ]
            }
          },
          "meal": {
            "type": "string",
            "enum": [
              "BREAKFAST",
              "LUNCH",
              "DINNER",
              "SNACK"
            ]
          }
        },
        "required": [
          "items"
        ]
      }
    }
  ],
  "output_config": {
    "effort": "low"
  },
  "fallbacks": "default"
}
```

</details>
