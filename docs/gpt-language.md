# GPT语与梗体中文

## 语言入口与加载

`src/main/resources/pack.mcmeta` 在原版语言菜单注册两个独立选项，地区均为简体中文，文字从左到右。
语言文件位于 `src/main/resources/assets/minecraft/lang/`。

| 菜单名称 | 语言文件 | 加载顺序 |
| --- | --- | --- |
| GPT语 | `gpt_CN.lang` | `en_US` → `zh_CN` → `gpt_CN` |
| 梗体中文 | `meme_CN.lang` | `en_US` → `zh_CN` → `meme_CN` |

- 客户端 `MixinLanguageManager_ChineseFallback` 在原版 `Locale.loadLocaleDataFiles` 读取资源前插入
  `zh_CN`，覆盖所有资源域。没有专门译文的模组词条沿用简体中文，缺中文时沿用英语。
  两种语言互不叠加，其他语言的加载顺序不变。切换语言、重启及资源重载都走原版流程。
- mixin 仅登记在早期配置的 `client` 列表，专用服务器不加载客户端类。

## 翻译边界

- 以 `tmp/lang/en_US.lang` 的键与顺序为母本，以 `tmp/lang/zh_CN.lang` 对照含义。
- 文件包含两者共有的 **1,608 个不同键**。母本中重复的 `entity.Arrow.name` 只输出一次。
- 下列四个英文键没有中文对照，两份文件均不收录：
  `options.aoDesc1`、`options.viewBobbingDesc1`、`options.renderCloudsDesc1`、`potion.potency.0`。
- 两份译文都用用途、外观或玩家经历暗示物品和方块，避免直接写出原名。同族变体保留颜色、材质等区分线索。
  例如 `tile.workbench.name` 在 GPT语中为“九宫格需求实现中心”，在梗体中文中为“九宫格许愿池”。
- GPT语用咨询答复、风险评估和项目管理的口吻过度解释。梗体中文使用谐音、玩家黑话和场景笑话，
  菜单、成就、死亡消息和指令反馈也分别改写。删档、外链和权限提示需要说清操作与后果。
- 保留参数语义、指令字面量、百分号转义、罗马数字等级、唱片名称及署名。梗体中文为唱片追加短评。
  指令反馈以英文的参数顺序为准，避免沿用中文参照中个别重复、错位的参数。

## 维护与验证

两份译文均为原创静态语言资源，随模组发布，无需联网或运行时生成文本。

交付前检查共有键覆盖、重复键、英文格式参数与顺序，核对语言元数据与客户端 mixin 登记。
编译验证遵循根目录 `AGENTS.md`。运行 `processResources` 后可在 `build/resources/main/` 核对资源。

界面校对时留意世界列表的短按钮，尤其是 `selectWorld.recreate`。用原版字体核对宽度后，
还需实际切换两种语言，确认不同界面比例下的排版与模组中文回退。
