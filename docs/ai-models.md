# AI 模型选型与价格

| 项 | 内容 |
|---|---|
| 查询日期 | 2026-11-22 |
| 用途 | Kilo 的拍照识别、文字拆解、AI 对话和每日一句 |
| 硬性要求 | ① 能看图(image_url);② 支持工具调用(tools / tool_calls);③ 有 OpenAI 兼容的 `/chat/completions` 接口,或者是 Kilo 原生支持的 Gemini / Claude(0.2.0-beta.2 起) |
| 验证方式 | 在 Kilo「我的 → AI 设置」填好后点「连接测试」,三项全过才算可用 |

> 价格会变。下表每行标了来源可信度:**官方** = 官方价格页原文;**官方(摘要)** = 官方页面过长,该行来自页面摘要;**非官方** = 新闻 / 第三方整理,官方页面没能读到。正式用之前以控制台价格为准。

---

## 1. 一句话结论

- **候选主力:Gemini 4 Hydrogen**。2026-11-22 你在 Kilo 之外试过 Hydrogen 和 Neon,感觉效果不错;2026-11-26 在 Kilo 0.2.0-beta.2 里走原生接口,连接测试通过,拍照识别的效果还没有系统对比过。每次识别约 0.04 元(不含思考 token),每天 10 次一个月约 11 元;有免费层可以先用着。要更准可以换 Gemini 4 Neon,价格是 Hydrogen 的两倍,且没有免费层。实测记录见 §5。
- **个人使用,价格不是主要考虑**:按每天 10 次识别估算,便宜的模型一个月不到 1 元,Gemini 4 这一档十几到几十元。选模型主要看**中餐识别准不准、网络能不能连、工具调用稳不稳**。
- **国内直连的备选**(没有海外网络时):
  1. **先跑通流程:智谱 GLM-4.6V-Flash**。官方标注"完全免费",并且明确支持"图片 + 工具调用"。但它是 9B 小模型,免费版有限速,识别精度一般。
  2. **日常主力:阿里百炼 qwen3-vl-plus**。中文和中餐场景表现好,每次识别约 0.005 元,新用户在北京地域有 100 万 token 免费额度(90 天)。
  3. **想再省一点:豆包 doubao-seed-2.0-lite**。每次识别约 0.002 元。
  4. **DeepSeek `deepseek-flash`** 很便宜,能看图也能调工具,但实测识别效果一般。
- **其他海外选择**:Gemini 2.5 / 3.1 Flash-Lite 更便宜,也有免费层;GPT-5 mini 也很便宜;Claude Haiku 5.5 价格很低,0.2.0-beta.2 起 Kilo 已支持 Claude 原生接口,还没用真实 Key 测过。

---

## 2. 价格对比

单位:每百万 token。国内模型为人民币(元),海外模型为美元。分档价格只列最低档,一次识别远低于 32K token,用不到更高档。

### 2.1 国内(可直连)

| 服务商 | 模型 ID | 输入 | 输出 | 看图 | 工具调用 | 来源 |
|---|---|---|---|---|---|---|
| 智谱 | `glm-4.6v-flash` | 免费 | 免费 | ✅ | ✅ 官方文档写明可与图片一起用 | 官方(免费限速) |
| 智谱 | `glm-4.6v` | 1 元 | 3 元 | ✅ | ✅ | 非官方(价格页需 JS 渲染,没能读到) |
| 阿里百炼 | `qwen3-vl-plus` | 1 元 | 10 元 | ✅ | 待连接测试 | 官方;思考 / 非思考同价;新用户 100 万 token 免费(北京,90 天) |
| 阿里百炼 | `qwen3.8-omni-flash` | 0.8 元 | 2.7 元 | ✅(全模态) | 待连接测试 | 官方 |
| 火山方舟 | `doubao-seed-2.0-mini` | 0.2 元 | 2.0 元 | 待确认 | 推荐 Seed 2.0 系列 | 官方(0–32K 档) |
| 火山方舟 | `doubao-seed-2.0-lite` | 0.6 元 | 3.6 元 | ✅ 全模态理解 | 推荐 Seed 2.0 系列 | 官方(0–32K 档) |
| 火山方舟 | `doubao-seed-2.1-lite` | 0.8 元 | 2.7 元 | 待确认 | 待连接测试 | 官方 |
| DeepSeek | `deepseek-flash`(V4.1-Flash-1017) | $0.15 闲时 / $0.30 高峰 | $0.60 闲时 / $1.20 高峰 | ✅ | ✅ | 官方;美元计价;默认开启思考;实测识别效果一般 |

说明:
- 搜索结果里提到的 `qwen3-vl-flash`(0.15 / 1.5 元)现在已经不在百炼官方价格表里,`qwen-vl-plus`、`qwen-vl-max` 也不在,所以没列。
- 火山方舟的模型 ID 要用控制台里带版本号的完整名字,比如官方示例里的 `doubao-seed-2-1-pro-260915`。
- DeepSeek:模型名用 `deepseek-flash`,旧名 `deepseek-v4-flash`、`deepseek-v4-flash-vision-exp` 仍然能用,但实际都由 V4.1-Flash-1017 处理,按 Flash 价格计费。高峰时段是工作日 UTC 01:00–04:00 和 06:00–10:00(北京时间 9:00–12:00、14:00–18:00),价格翻倍,其他时段为闲时价。`deepseek-v4-pro` 不支持看图。

### 2.2 海外(国内通常无法直连)

| 服务商 | 模型 ID | 输入 | 输出 | 看图 | 工具调用 | 来源 |
|---|---|---|---|---|---|---|
| Google | `gemini-4-hydrogen` | $1.50 | $7.50 | ✅ | ✅ 官方文档写明支持,未在 Kilo 测试 | 官方;**有免费层**;思考 token 按输出计费;候选主力 |
| Google | `gemini-4-neon` | $3.00 | $15.00 | ✅ | ✅ 官方文档写明支持,未在 Kilo 测试 | 官方;**无免费层** |
| Google | `gemini-4-argon` | $2.00 → $4.00 | $10.00 → $20.00 | ✅ | — | 官方;无免费层;2026-12-01 起价格翻倍 |
| Google | `gemini-4-carbon` | $2.00 → $4.00 | $10.00 → $20.00 | ✅ | — | 官方;无免费层;最强推理型号;2026-12-01 起价格翻倍 |
| Google | `gemini-2.5-flash-lite` | $0.10 | $0.40 | ✅ | ✅ | 官方(摘要);有免费层 |
| Google | `gemini-3.1-flash-lite` | $0.25 | $1.50 | ✅ | ✅ | 官方(摘要);有免费层 |
| Google | `gemini-3.5-flash-lite` | $0.30 | $2.50 | ✅ | ✅ | 官方;有免费层 |
| Google | `gemini-3.8-flash` | $0.75 → $1.50 | $3.75 → $7.50 | ✅ | ✅ | 官方;优惠价到 2026-12-31,2027-01-01 起涨回原价 |
| OpenAI | `gpt-5-nano` | $0.05 | $0.40 | ✅ | ✅ | 官方价格;推理模型,思考 token 按输出计费 |
| OpenAI | `gpt-5-mini` | $0.25 | $2.00 | ✅ | ✅ | 官方价格;推理模型 |
| OpenAI | `gpt-5.4-nano` | $0.20 | $1.25 | ✅ | ✅ | 官方价格 |
| OpenAI | `gpt-5.4-mini` | $0.75 | $4.50 | ✅ | ✅ | 官方价格 |
| Anthropic | `claude-haiku-5-5` | $0.10 | $0.50 | ✅ | ✅ | 官方参考(2026-11-03);≤100K 输入的价格;默认开启思考 |
| Anthropic | `claude-haiku-4-5` | $1.00 | $5.00 | ✅ | ✅ | 官方参考 |
| Anthropic | `claude-sonnet-5-5` | $2.00 | $10.00 | ✅ | ✅ | 官方参考 |

说明:
- Gemini 的 2.5 Flash 已废弃,2026-12-01 起请求会自动转到 3.5 Flash-Lite 并按它的价格计费。
- Gemini 免费层:官方价格页在 Gemini 4 Hydrogen、3.6 / 3.8 Flash 行都注明免费层数据"会被用于改进产品",付费层不会。照片里如果有不想给 Google 的内容,就用付费层。
- Gemini 付费层要先预付(2026-11-26 实测):新开的 Google Cloud 免费试用账号挂上 Google AI Pro 每月 10 美元赠金后,用该项目的 Key 通过 OpenAI 兼容接口调 `gemini-4-neon`(无免费层),返回 `402 RESOURCE_EXHAUSTED`:"Your prepayment credits are depleted"。和官方计费文档一致:Prepay 余额为 0 时不会使用 Cloud 赠金,要先在 AI Studio 的 Billing 页购买至少 5 美元的预付额度,之后先扣赠金、再扣预付余额。同日预付 5 美元(自动充值关闭)后,用同一个 Key 调 `gemini-4-neon` 测试通过。
- Gemini 4 系列官方定位:Carbon 推理最强;Argon 是更省 token 的 Carbon;Neon 是前沿水平、完成任务快;Hydrogen 面向日常使用,四个里最便宜。官方模型页推荐新项目用「Gemini 4 Hydrogen 或 3.5 Flash-Lite」。
- OpenAI 价格页没写各模型的看图和工具能力,表中这两列是我对 GPT-5 系列的已有了解,建议用连接测试确认。
- Claude 走 Anthropic 原生接口(Messages API),不是 OpenAI 兼容格式。0.2.0-beta.2 起 Kilo 已支持,还没用真实 Key 测过。

---

## 3. 每次识别花多少钱

**估算前提**(一张照片,一次请求):
- 输入约 2,000 token:系统提示词和工具定义约 700,外加一张长边 1280 px 的照片约 1,000–1,600 token。各家计算图片 token 的方式不同,比如 Claude 大约每 28×28 像素算 1 个 token,1280×960 约 1,570 个。
- 输出约 300 token:3–4 种食物的工具调用 JSON。
- 不含思考 token。推理模型或开着思考模式时,每次可能多出 500–2,000 个输出 token,费用按输出单价另算。
- 汇率按 1 美元 ≈ 7.1 元粗算。

| 模型 | 每次识别 | 每月 300 次(每天 10 次) |
|---|---|---|
| glm-4.6v-flash | 0 | 0 |
| doubao-seed-2.0-mini | ≈ 0.001 元 | ≈ 0.3 元 |
| gpt-5-nano | ≈ 0.0016 元(不含思考) | ≈ 0.5 元 |
| doubao-seed-2.0-lite | ≈ 0.0023 元 | ≈ 0.7 元 |
| gemini-2.5-flash-lite | ≈ 0.0023 元 | ≈ 0.7 元 |
| qwen3.8-omni-flash / doubao-seed-2.1-lite | ≈ 0.0024 元 | ≈ 0.7 元 |
| claude-haiku-5-5 | ≈ 0.0025 元(不含思考) | ≈ 0.8 元 |
| glm-4.6v | ≈ 0.003 元 | ≈ 0.9 元 |
| qwen3-vl-plus | ≈ 0.005 元 | ≈ 1.5 元 |
| gpt-5.4-nano | ≈ 0.0055 元 | ≈ 1.7 元 |
| gemini-3.1-flash-lite | ≈ 0.0067 元 | ≈ 2 元 |
| gpt-5-mini | ≈ 0.008 元(不含思考) | ≈ 2.3 元 |
| gemini-3.5-flash-lite | ≈ 0.0096 元 | ≈ 2.9 元 |
| deepseek-flash | ≈ 0.0034 元闲时 / 0.0068 元高峰(不含思考) | ≈ 1–2 元 |
| gemini-3.8-flash | ≈ 0.019 元(明年 ≈ 0.037 元) | ≈ 5.6 元 |
| gpt-5.4-mini | ≈ 0.02 元 | ≈ 6 元 |
| claude-haiku-4-5 | ≈ 0.025 元 | ≈ 7.5 元 |
| **gemini-4-hydrogen** | **≈ 0.037 元(不含思考;免费层 0)** | **≈ 11 元** |
| claude-sonnet-5-5 | ≈ 0.05 元 | ≈ 15 元 |
| gemini-4-neon | ≈ 0.075 元(不含思考) | ≈ 22 元 |

Gemini 4 和 DeepSeek Flash 默认都会思考(Kilo 把 Gemini 3 / 4 的思考强度设成了 low,见 §4)。如果每次多出约 1,000 个思考 token:Hydrogen 每次多约 0.053 元,Neon 多约 0.11 元,DeepSeek Flash 多约 0.004 元(闲时)。

文字拆解(比如「早餐两个鸡蛋一杯豆浆」)不带图片,输入只有约 800 token,大约是上表的一半。

---

## 4. 在 Kilo 里怎么填

「我的 → 模型服务」进入「AI 设置」，先选「服务商」，地址和默认模型会自动填好，再粘贴这家的 API Key。每个服务商各自保存一个 Key，来回切换不用重新输入。（0.2.0-beta.2 起）

| 服务商 | 协议 | 默认地址 | 默认模型 | API Key 在哪拿 |
|---|---|---|---|---|
| Google Gemini | Gemini 原生(generateContent) | `https://generativelanguage.googleapis.com/v1beta` | `gemini-4-hydrogen` | Google AI Studio |
| Anthropic Claude | Claude 原生(Messages API) | `https://api.anthropic.com` | `claude-opus-5-5` | Claude Console |
| OpenAI | OpenAI 兼容 | `https://api.openai.com/v1` | `gpt-5-mini` | OpenAI Platform |
| DeepSeek | OpenAI 兼容 | `https://api.deepseek.com` | `deepseek-flash` | DeepSeek 开放平台 |
| 阿里云百炼 | OpenAI 兼容 | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen3-vl-plus` | 百炼控制台 → API-KEY |
| 火山方舟 | OpenAI 兼容 | `https://ark.cn-beijing.volces.com/api/v3` | 需填控制台里带版本号的完整 ID | 方舟控制台 → API Key |
| 智谱 GLM | OpenAI 兼容 | `https://open.bigmodel.cn/api/paas/v4` | `glm-4.6v-flash` | 智谱开放平台 → API Keys |
| Kimi / 硅基流动 / OpenRouter / xAI | OpenAI 兼容 | 各家官方地址 | 需自己填 | 各家控制台 |
| 自定义 | OpenAI 兼容 | 自己填 | 自己填 | — |

- **OpenAI 兼容**：Kilo 会在 Base URL 后面拼上 `/chat/completions`。
- **Gemini 原生**：Gemini 3 / 4 会把思考强度设为 `low`，否则 Hydrogen 默认用 `high`，拍照识别要等很久。
- **Claude 原生**：
  - 支持的模型会把 `effort` 设为 `low`。
  - Opus 5.5 / 5、Sonnet 5.5、Fable 5.1 / 5.2 在官方地址上默认开启拒答时的服务器端自动换模型（`fallbacks`）。
  - 默认模型是 `claude-opus-5-5`。想省钱可以改成 `claude-haiku-5-5`，价格约为它的四十分之一。

填好后点「连接测试」,三项全过才算可用:
- **连接**失败:检查 Base URL、模型名和 Key,海外服务检查网络。
- **工具调用**失败:这个模型不能用来记录,换一个。
- **图片输入**失败:这个模型不能拍照识别,只能做文字拆解。

请求怎么拼、prompt 原文见 [ai-pipeline.md](ai-pipeline.md)。

---

## 5. 实测记录

主观结论,样本少,后面可以补上量化对比。"在哪测"一列区分是不是在 Kilo 里接入测的。

| 日期 | 模型 | 在哪测 | 结论 |
|---|---|---|---|
| 2026-11-22 | DeepSeek V4.1 Flash(`deepseek-flash`) | Kilo | 能用,但识别效果一般 |
| 2026-11-22 | Gemini 4 Hydrogen | Kilo 之外 | 感觉效果不错;还没在 Kilo 里接入测试 |
| 2026-11-22 | Gemini 4 Neon | Kilo 之外 | 感觉效果不错;还没在 Kilo 里接入测试;价格是 Hydrogen 的两倍,无免费层 |
| 2026-11-26 | Gemini 4 Hydrogen(`gemini-4-hydrogen`,OpenAI 兼容接口) | Kilo 0.2.0-beta.1 | 文字对话正常;拍照识别超时(OkHttp 默认 10 秒读超时,beta.2 已修复) |
| 2026-11-26 | Gemini 4 Hydrogen(`gemini-4-hydrogen`,原生接口) | Kilo 0.2.0-beta.2 | 连接测试通过;拍照识别效果待反馈 |

---

## 6. 后续可以做的

- **按任务分配模型**:拍照识别用 Gemini 4 Hydrogen 保证准确,文字拆解和 AI 对话用更便宜的模型(比如 `deepseek-flash` 或 Flash-Lite)。需要在 AI 设置里支持配置两套模型。
- **关闭思考或降低思考强度**:Gemini 3 / 4 已设为 low,Claude 已把 effort 设为 low(0.2.0-beta.2 起)。DeepSeek Flash、qwen3-vl-plus、GPT-5 系列还是默认设置,可能会思考,识别会变慢、输出 token 变多。可以在 AI 设置里加一个「额外请求参数」,按服务商关掉思考或调低强度,先测一下对准确度的影响。
- **对比测试**:用 10–20 张自己的饭菜照片,在 2–3 个候选模型上各跑一遍,对比热量误差和需要手动改份量的比例,再定主力模型。

---

## 7. 来源

- DeepSeek API 价格:<https://api-docs.deepseek.com/quick_start/pricing>
- Gemini 模型说明(含 Gemini 4 定位):<https://aistudio.google.com/docs/models>

- 阿里云百炼 模型调用价格:<https://help.aliyun.com/zh/model-studio/model-pricing>、<https://docs.bailian.console.aliyun.com/zh/model-studio/model-pricing>
- 火山方舟 模型价格:<https://docs.volcengine.com/docs/82379/1099320>;Function Calling:<https://docs.volcengine.com/docs/ark/function-calling?lang=zh>
- 智谱 GLM-4.6V 文档:<https://docs.bigmodel.cn/cn/guide/models/vlm/glm-4.6v>;价格报道:<https://zhuanlan.zhihu.com/p/1981490622914375917>、<https://www.sohu.com/a/963026961_122396381>
- Gemini API 价格:<https://aistudio.google.com/docs/pricing>;OpenAI 兼容:<https://aistudio.google.com/docs/openai>
- OpenAI API 价格:<https://developers.openai.com/api/docs/pricing>
- Anthropic Claude 价格:<https://platform.claude.com/docs/en/about-claude/pricing>(本文用的是 2026-11-03 的缓存数据)
