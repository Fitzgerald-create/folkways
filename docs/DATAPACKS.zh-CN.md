# 数据包、标签与资源库文件夹

[English](DATAPACKS.md) · 简体中文

> **预发布阶段：** 数据包格式、文件夹结构和标签 ID 仍可能随版本变化，更新后请重新核对本页。

## 资源库文件夹

服务器会把 `<游戏目录>/folkways/` 当作一个额外的数据包读取。这个数据包名为“Folkways 资源文件夹”，始终启用；其中的文件以 `local` 命名空间载入，不会与其他数据包的 ID 冲突。不同种类的文件放在各自的分类文件夹中：

| 分类 | 文件夹 | 数据包中的对应位置 | 内容 |
|---|---|---|---|
| `pattern` | `<游戏目录>/folkways/pattern/` | `data/<ns>/folkways/pattern/` | Starlark 建筑样式（`.star`） |
| `district` | `<游戏目录>/folkways/district/` | `data/<ns>/folkways/district/` | Starlark 区划种类（`.star`） |
| `piece` | `<游戏目录>/folkways/piece/` | `data/<ns>/folkways/piece/` | 供样式拼接使用的结构构件（`.nbt`） |
| `blueprint` | `<游戏目录>/folkways/blueprint/` | `data/<ns>/folkways/blueprint/` | 整栋建筑，在“蓝图”页放置（`.nbt`） |
| `resident_model` | `<游戏目录>/folkways/resident_model/` | `data/<ns>/folkways/resident_model/` | 基岩版格式的居民模型 |
| `resident_skin` | `<游戏目录>/folkways/resident_skin/` | `data/<ns>/folkways/resident_skin/` | 玩家布局的皮肤（`.png`） |

- 文件夹可以多层嵌套。文件的 ID 是它在分类文件夹内的路径（去掉后缀）。例如 `<游戏目录>/folkways/blueprint/farm/barn.nbt` 的 ID 是 `local:blueprint/farm/barn`。
- 文件名可以使用任意字符，包括大写字母、空格和中文。资源 ID 只允许 `a-z 0-9 _ - .`，所以其他名字在内部会编码成以 `__utf8_` 开头的形式；书和选择列表中仍显示原名。本来就是小写的名字保持不变。
- 启动时会自动创建各分类文件夹。修改文件后执行 `/reload` 生效。
- `/folkways library`（需要管理员权限）会显示文件夹路径，点击即可打开；随后按分类列出各数据包载入的条目数，以及每个被拒绝的文件和原因。

### 玩家自己的文件夹

玩家客户端也会读取自己的 `<游戏目录>/folkways/`，但只用于建造：

- **样式和构件：** 玩家自己的文件会加到服务器提供的内容之中。如果 ID 与服务器的相同，以玩家的为准。
- **蓝图：** 显示在“蓝图”页的“我的文件夹”下，放置时上传到服务器；共享客户端文件会在服务器创建一份受管理的副本，单个文件上限为 2 MiB。
- **居民模型和皮肤只来自服务器。** 客户端会把服务器发来的内容缓存在 `<游戏目录>/folkways/.cache/resident_models/`，请勿手动修改这个缓存。

### 各分类的规则与上限

**`pattern`（`.star`）**
- 样式需要定义 `draw(site)`。没有 `draw` 的文件视为共享库，供其他样式用 `load()` 引用，例如 `load("folkways_vanilla:materials.star", "NAME")`；
  也可加载标准模块 `@std//math` 和 `@std//text`。
- 样式可定义 `on_built(b)`，在建成后登记建筑周边的普通方块和设施（`b.lot` 提供标记的地面，标签为 `card` 的格子承载所建设施的卡片）。
- 绘制时提示未注册的方块 ID，这些方块不会建造。
- 样式还可以设置 `knobs`、`lang`、`accepts`（例如 `["zone"]` 或 `["path"]`）、`phases`、`capture`、`detail` 和 `grain`。`detail = "bits"` 需要 Core 的 Chisels & Bits 联动。
  Vanilla 在内置数据包 `mod/folkways_vanilla:chiselsandbits` 中提供 `folkways_vanilla:pavilion` 等样式。
- 路径样式可声明 `way_limits`（最短长度、坡度、桥头引道、涉水）供区划规划使用。
- `mounts` 列出样式能挂在哪些表面上：`"floor"`（默认）、`"wall"`、`"ceiling"`。主体始终朝上绘制；`site.mount`、`site.anchors`
  和 `site.normal` 描述挂载方式，Vanilla 的 `house_kit.star` 提供生成支撑的 `attach()`。挂载的草图必须连到挂载格。
- 载入和绘制有步数、时间（`blueprints.drawSeconds`）和内存上限，草图有尺寸上限（`blueprints.maxBuildCells`、`blueprints.maxBlueprintVolume`），
  服务器发给每名玩家的样式源码也有总量上限。
- `folkways_vanilla:house_generator` 是住宅生成器，复用 `house_kit.star`、`site.rand`/`site.pick` 与 `piece`/`variants` 组合屋顶、侧翼、门廊、立面与细部单元，并以各自调色板绘制仓库已有的 `timber`、`jp`、`med`、`hui`、`nordic`、`desert`、`tropical` 住宅套件风格（不新增方块或美术资源）。最小单元清单与整数权重放在 `data/<ns>/folkways/house_generator/config.json`，随 `/reload` 重载，默认取最保守档（只有基线单元权重为 1）。`style` 指定默认风格，可选的 `styles` 对象可为任一受支持风格单独覆盖 `units`；未覆盖的风格使用顶层 `units`。新建在平地上的居民区 `home`/`small_home` 地块通过区划种类的 `generators` 映射接入它，并按区划风格绘制；手动布置预览提供风格选择、seed 换一栋与五个槽位单元覆盖。确认施工后冻结：已确认蓝图照原样建造，同时把冻结记录（订单或建筑 ID、风格、seed、样式模块版本、设置指纹、槽位选择与覆盖）存入殖民地的 `folkways_core:houses` 数据包，之后重载配置/样式或普通施工都不会改变它。旧地块、固定角色（shop/tavern/well）、白名单之外的风格与本地挂载地块不迁移也不重抽，固定蓝图、捕获建筑、旧住宅与既有道路规则不变。不登记建筑、方块、容器、物品或实体。
- 样式自身文本的翻译方式见 [CONTRIBUTING.zh-CN.md](CONTRIBUTING.zh-CN.md#翻译与建筑样式)。

**`district`（`.star`）**
- 服务端的区划种类声明所属层（`base` 或 `right_of_way`）、参数、地块与街巷参数、角色对应的建筑样式模板、交叉样式及布局；
  布局用 `place(role, per = N)` 和加权的 `fill(weights)` 分配角色。
- 区划副本可用 `pattern_namespace` 指定相对样式名所属的原始数据包命名空间。
- 通行权种类的 `pattern` 若接受路径，就沿涂抹带的中心线绘制，涂抹带宽度传给 `breadth` 指定的参数。`bridge` 和 `bridge_knobs`
  选择跨越水面或空洞的样式，`fixed` 传入固定参数值，`requires` 列出该种类需要的模组。作为屏障的线状种类（如城墙）可设置
  `network = False`，并用 `crossings`（`street` 交叉，或写作 `"self"` 由自己绘制）声明道路如何穿过。
- 基础种类可以用 `street` 指定街巷样式，用 `mounted_roles`、`mounted_lots`、`mounted_streets` 设置崖壁和天花板上的地块与街道，
  用 `grading` 处理太陡的地块，并可设置地块参数 `irregularity`。Vanilla 的默认值是它的 `district_*` 样式。
- 基础种类可改用 `field = "namespace:zone_kind"`：在涂抹的地面上建一个区域设施，同名参数传给设施，可选用 `fence` 样式和 `street` 栅栏门交叉围起来。
- 农田类种类可以提供一个 `fence` 选择旋钮，选项是绘制轮廓的样式 id；`folkways_core:none` 表示不设轮廓、不留栅栏门。没有该旋钮的种类，以及旋钮出现之前涂抹的区划，沿用种类自身的 `fence` 样式。农场种类提供 `folkways_vanilla:district_field_fence`、`folkways_vanilla:district_field_wall` 与 `folkways_core:none`。
- 原版模块提供居民区、农场、林场、道路、城墙、清场以及（安装 Create 时的）铁路种类。
- 建筑样式可静态声明 `footprint(width=(a,b), depth=(c,d), front="street")`，并以标签 `entry` 标记入口。
- 基础种类可用 `generators = {"home": "house_generator", ...}` 声明这些角色的新建平地地块改由住宅生成器绘制，而不是该角色的固定样式；固定角色及旧地块、挂载地块仍保持原样式。

**`subarea_kind`（`.json`）**
- 子区状态放在 `data/<ns>/folkways/subarea_kind/<name>.json`（ID 为 `<ns>:<name>`），随世界加载和 `/reload` 重载；校验失败被跳过的文件会记录日志并保留在 `SubareaKindConfigs.diagnostics()` 中。文件必须给出 `parent_facility`、`parent_category` 或两者：设施自己声明的状态会取代大类候选，只有设施没有自己的状态时才使用大类候选。`schema_version`（可选，默认 1）必须为 1，`label` 必填，未知顶层键会拒绝整个文件。
- 可选字段：`icon`、`role`（随状态写入的子区角色）、`settings`（合并进子区设置的普通值）、`area_rule`、`rectangle_only`（默认 false）、`build` 与 `current_style`（`profile`、至多 8 个 `metrics`，以及可选的目标期望 `style` 样式 id，用于标记目标结构尚未建成）。
- `area_rule` 按地面列数计：`min_cells`（默认 0）、`max_cells`（默认 0，表示不设上限）与 `auto_split`（默认 false）。`auto_split` 为 true 时，超过 `max_cells` 的地面会按四邻居拆成若干连通块，每块都须落在 `min_cells`–`max_cells` 之间；首块保留原子区 ID，其余生成新的 `subarea-N` ID，所有块继承同一状态；无法这样拆分或含隐式默认子区会超过统一上限 64 时整次原子拒绝。总区自身至多容纳 `districts.maxDistrictCells` 个地面列（默认 4096），更大的总区设置状态会被 `zone_too_large` 拒绝，不写入也不截断。
- `rectangle_only` 为 true 时只接受地面列恰好填满其包围矩形的子区；空洞、缺角或 L 形都会以 `not_rectangle` 拒绝。
- `build` 声明 `structure` 与可选字符串 `parameters`，交给代码中为该结构注册的规划器。随包唯一规划器是 `folkways_vanilla:shed_frame`：沿子区边框每隔 `post_spacing` 格（角点与最远边必设）在地面柱顶以上立 `post_height` 根橡木原木支柱，棚顶层位于地面 + 1 + `roof_height`，边框用橡木木板、内部用玻璃。三个参数默认均为 5，必须是正整数且 `post_height <= roof_height`。所有列地面高度必须一致，所有规划格必须已加载且为空气；否则整次状态写入被拒绝，不写入状态、不下单、不改动世界。订单只在该状态写入后才下达，订单名为 `subarea:<district>:<subarea>`（超过 64 字符时改用基于 UUID 的回退名）。声明了结构但还没有注册规划器的状态只写状态、不下单。
- 随包状态为 `farm.field`、`farm.garden`（至多 95 列，自动拆分）、`farm.shed`（`rectangle_only`、`shed_frame`）与 `farm.storage`。
- 涂抹农场区划只建轮廓，地面按子区逐块耕作。创造模式下，选择了「立即完成」的玩家给农场子区设定状态时，该子区的地面会立刻翻耕、播种并灌水；否则由居民耕作。没有划入子区的地面完全不耕作：居民只耕种显式子区。
- 用手册划出的持有区也以同样方式划分子区，入口是卡片上的「子区」：每块只给角色，不设状态。

**`piece`（`.nbt`）**
- 原版结构文件，压缩或未压缩均可，每个上限 8 MiB。
- 样式通过 `template("ns:name", ...)` 使用构件。
- 构件和蓝图合计最多向玩家发送 256 个。

**`blueprint`（`.nbt`）**
- 原版结构文件，整体放置，不会被样式拼接；放置时按 `[blueprints]` 上限检查尺寸。
- 蓝图可附带同名 `.star` 文件，像样式一样定义 `on_built(b)`。
- 使用建设选区工具中的“采集蓝图”可以把选中的区域在服务器上同时保存为蓝图和构件，上限 2 MiB。采集的蓝图在共享给聚落前仅创建者可见；数据包蓝图公开且只读。

**`resident_model`（每个模型一个文件夹）**

```text
resident_model/<模型>/
  main.json              基岩版几何模型
  main.animation.json    至少包含一个动画
  textures/*.png         每张贴图各自成为一种外观
  folkways.json          可选
```

- `folkways.json` 可以设置动画片段名 `idle_animation`、`walk_animation`、`work_animation` 和 `seated_animation`，以及 `leisure_animations`、
  `weight`（被抽中的权重，默认 1）和 `fallback` 备用皮肤。没有它时，片段名沿用 Yes Steve Model：`idle`、`walk`、`swing_hand`，以及 `ride` 或 `sit`。
- 外观 ID 为 `<ns>:model/<模型>/<贴图名>`。
- 模型通过 GeckoLib 渲染；客户端没有安装 GeckoLib 时显示备用皮肤。

**`resident_skin`（`.png`，可附 `.json`）**
- 使用玩家皮肤布局：正方形，宽度为 64 的整数倍（64、128……）。
- 同名的 `<名字>.json` 可以写 `{"arms": "slim", "weight": 2}`；不写时会根据像素自动判断细手臂还是粗手臂。
- 外观 ID 为 `<ns>:skin/<名字>`。
- 模型和皮肤共用同一份额度：单个文件上限 8 MiB，合计上限 32 MiB。

## 数据包注册表

以下是数据包注册表，在载入世界时读取，`/reload` 不会更新它们。

| 注册表 | 文件夹 | 内容 |
|---|---|---|
| `folkways_vanilla:resident_look` | `data/<ns>/folkways_vanilla/resident_look/` | 一种外观，可以是皮肤或模型 |
| `folkways_vanilla:resident_look_set` | `data/<ns>/folkways_vanilla/resident_look_set/` | 一组外观，聚落可在“模型池”页选用 |
| `folkways_vanilla:resident_name` | `data/<ns>/folkways_vanilla/resident_name/` | 名字和姓氏，供“姓名池”页使用 |

```json
{"type": "skin", "texture": "mypack:textures/entity/farmer.png", "arms": "slim", "weight": 2}
```

- 外观用到的贴图和模型属于客户端资源，需要由资源包提供。
- 模型外观还需要 `geometry`、`animations`、`texture` 和一个 `fallback` 备用皮肤。
- 注册表外观与资源库文件夹中的外观 ID 相同时，以注册表为准。

```json
{"looks": ["mypack:farmer", "local:skin/farmers/wren"]}
```

```json
{"names": ["Ada", "Bram"], "surnames": ["Holt", "Ward"]}
```

- 每个名字 1–16 个字符，`surnames` 可省略。
- 新聚落从所有姓名组合并后的列表中抽取。
- 要替换内置名字，覆盖 `folkways_vanilla:default` 即可。

`folkways:trait` 注册表从 `data/<ns>/folkways/trait/*.json` 读取人类居民的特质，每位居民抽取两个相容的特质。例如：

```json
{"translation":"mypack.trait.careful","modifiers":[{"op":"multiply","stat":"folkways_core:work_speed","value":0.95}],"weights":{"comfort":1.2},"excludes":["folkways_vanilla:easygoing"]}
```

`modifiers` 调整居民的数值或标志，可限定工种或活动；`weights` 调整聊天、追求舒适等行为倾向；`excludes` 和 `compatibility` 决定特质如何搭配。

Talk 的 `folkways_talk:persona` 注册表从 `data/<ns>/folkways_talk/persona/*.json` 读取附加人设，仅影响 AI 台词。
`match` 按外观 ID、名字或两者选择居民，匹配最好的一项生效：

```json
{"match":{"look":"mypack:resident","name":"青禾"},"priority":100,"description":"说话温和，称呼亲切。"}
```

`folkways:immigration` 注册表从 `data/<ns>/folkways/immigration/*.json` 读取移民要求。聚落人口达到 `population` 的条目全部生效，
设定 `average_mood`、`average_bedroom_grade`、`average_bed_safety`、`average_bedroom_comfort` 等全聚落的最低要求。空床和存粮始终必需。
Vanilla 提供 `founding`、`hamlet`、`village` 和 `town`。

```json
{"population":10,"average_mood":55,"average_bed_safety":2}
```

## 其他数据文件

**同一配置目录里同名文件有多份时。** 调参文件 `folkways/street_crowd/config.json`、`folkways/metric/config.json`、
`folkways/metric/mood.json`、`folkways/facility_memory/{config,talk,tags}.json`、`folkways/work_assignment/config.json`、
`folkways/house_generator/config.json` 与 `folkways/social/{relationships,topics,preferences,exclusive}.json` 都可以在多个命名空间里
各有一份。每次重载按资源 ID 顺序（先命名空间、后路径）读取并逐键叠加：后一份文件只在它写出键的地方生效，它没写的键保留
前面文件写出的值，没有任何文件写出的键取解析器自己的默认值。对象会逐键叠加到叶子，因此后一份 `ceilings` 只写一个指标时，
前一份写出的其他指标仍然保留；数组与其余值整值替换。校验失败的文件会在该加载器的 diagnostics 列表中报告并被丢弃，前面文件
写出的值保持不变。模组自带的文件也是这些文件之一：命名空间字母序排在 `folkways_core` / `folkways_vanilla` 之后的数据包会
逐键覆盖随包值，排在之前的则会在随包文件写出键的地方被随包文件覆盖。其他数据文件不按此叠加，例如 `folkways/feed/config.json`
只保留最后读到的那一份，整份替换其余。

设施定义通过 `ui.card` 声明卡片，例如
`{"build": [{"flag": "enabled"}], "control": [{"button": "open"}]}`：建造侧放设置，控制侧放手动操作和读数。
任一侧均可省略；可选的 `ui.places` 偏移可以移动卡片。

| 文件 | 作用 |
|---|---|
| `data/<配方命名空间>/crafting_perks/<配方路径>.json` | 居民工匠拥有对应专长时，为某个配方返还材料或产出副产品，例如 `{"refund": true, "byproduct": "minecraft:wheat_seeds", "count": 1}`。没有对应文件的配方不会获得这些效果。 |
| `folkways_vanilla:gameplay/fishing_discoveries`（战利品表） | 宝藏钓鱼专长找到的本地发现物。它们是主产出表之外的额外普通发现，不受风格/词条修正和品质判定影响；稀有鱼专长改为提高 M21 产出表的高阶概率，不再重采样 `minecraft:gameplay/fishing`。 |
| `folkways_core:colony_book`（配方） | 聚落之书的配方。 |

**设施主产出**

设施的主产出表放在 `data/<ns>/folkways/output/<name>.json`，随世界加载和 `/reload` 重载；校验失败的文件会在日志中报告并跳过，跳过文件与无法读取的 ID 也会保留在 `OutputProfiles.diagnostics()` 中。产出表只列主产出，不列副产物。

```json
{
  "schema_version": 1,
  "rolls": 2,
  "high_tier_chance": 0.25,
  "entries": [
    {"item": "minecraft:wheat", "weight": 3, "count": {"min": 2, "max": 4}},
    {"item": "minecraft:carrot", "count": 2},
    {"item": "minecraft:golden_apple", "weight": 1, "high_tier": true}
  ]
}
```

- `rolls`（1–64，默认 1）：每个周期做多少次权重抽取。
- `high_tier_chance`（0–1，默认 0）：一次抽取选中高阶条目的概率；掷中高阶但没有可用的高阶条目时退回普通条目，反之亦然。
- 每个条目必须有 `item`；`weight`（整数，默认 1）决定它在抽取中的权重占比；`count` 是整数或 `{"min", "max"}`（默认 1，单次抽取 0–65536）；`high_tier` 标记高阶条目。
- `schema_version`（可选，默认 1）必须为 1。未知字段、未知物品和越界数值都会使整个文件被拒绝。
- 内置钓鱼台产出表 `folkways_vanilla:fish` 列出普通条目鳕鱼、鲑鱼与高阶稀有鱼河豚、热带鱼；钓鱼台建筑词条的工作作用域效果经 M21 调整其高阶概率与数量。宝藏发现物留在 `folkways_vanilla:gameplay/fishing_discoveries` 中，不属于主产出表条目。

**设施加工**

设施加工节点放在 `data/<ns>/folkways/processing/<name>.json`（工作 ID 为 `<ns>:<name>`），为一座设施定义一个加工节点。文件随世界加载和 `/reload` 重载；校验失败的文件会在日志中报告并跳过，跳过文件与无法读取的 ID 也会保留在 `ProcessingProfiles.diagnostics()` 中。加工只通过设施格及其上方空间内既有的站点、燃料与存储方块运作：不注册任何方块、方块实体、容器或物品，从这些存储中取走输入与燃料，等待 `time_ticks`，再经 M21 与品质规则结算一份主产出放回存储。配方不产生副产物。

```json
{
  "schema_version": 1,
  "facility": "folkways_vanilla:mine",
  "work": "folkways_vanilla:smelting",
  "name": "folkways.processing.work.mine_smelting",
  "station_tag": "folkways_vanilla:building/mine/smelt_station",
  "fuel_block_tag": "folkways_vanilla:building/mine/fuel",
  "stations_min": 1,
  "fuel_blocks_min": 1,
  "stores_min": 2,
  "premium_chance_add": 0.05,
  "classify_outputs": false,
  "recipes": [
    {
      "id": "smelt_iron",
      "inputs": [{"item": "minecraft:raw_iron", "count": 1}],
      "fuel": {"tag": "folkways_vanilla:building/mine/fuel_items", "count": 1},
      "time_ticks": 100,
      "output": {"item": "minecraft:iron_ingot", "count": 1},
      "premium_chance_add": 0.0,
      "skip_premium_inputs": false
    }
  ]
}
```

- `schema_version` 默认 1，且只接受 1。`facility`、`work`（活动 ID）、`name`（卡片翻译键）、`station_tag`、`stores_min` 与 `recipes` 必填。`stations_min` 默认 1；`stores_min` 至少为 1。`fuel_block_tag` 是燃料方块的方块标签，存在时 `fuel_blocks_min` 默认为 1，否则为 0。设施内任意加工节点的站点或燃料标签方块都不会被当作存储。
- `premium_chance_add`（0–1，默认 0）为该工作叠加设施精品概率；`classify_outputs`（`true`/`false`，默认 false）按物品哈希把产出分摊到不同输出仓，而不是总偏向第一个仓。
- 每个配方需要 `id`（同一工作内唯一；无命名空间时沿用工作的命名空间）、1–8 个 `inputs` 与 `time_ticks`（1–1200000）。输入或燃料写作 `{"item" | "tag", "count"}`，`count` 默认 1；`output` 写作 `{"item", "count"}`，`count` 默认 1。
- 省略 `output` 会保留输入物品及其组件，只改变数量与品质；这类同物品配方要求单个输入且 `count` 为 1、输出数量为 1。`skip_premium_inputs`（默认 false）在选择输入时忽略已是精品的单位；配方的 `premium_chance_add` 与工作的数值相加。
- 未知字段、未知物品或标签、重复配方 ID 与越界数值都会拒绝整个文件。

**建筑词条档案**

建筑词条档案放在 `data/<ns>/folkways/building/<name>.json`（档案 ID 为 `<ns>:<name>`），为一座设施（`facility` 及可选 `variant`）定义四层求值。档案随世界加载和 `/reload` 重载；校验失败的文件会在日志中报告并跳过，`/reload` 还会报告同一轴两个根节点可能同时成立的静态冲突。求值结果从世界实时推导，不写入存档。

```json
{
  "facility": "folkways_vanilla:farm",
  "variant": "crop",
  "schema_version": 1,
  "craft_slots": 2,
  "beauty_slots": 1,
  "styles": [
    {"id": "field", "name": "building.farm.field",
     "when": {"all": [{"metric": "canopy", "at_most": 0.49},
                      {"metric": "crop_cells", "at_least": 96, "min_sample": 16}]}}
  ],
  "modes": [],
  "nodes": [
    {"id": "contiguous", "style": "field", "parent": "field", "min_grade": 1,
     "when": {"metric": "contiguous_crop_cells", "at_least": 96},
     "effects": [{"stat": "folkways_core:primary_output_count", "add": 0.05}]}
  ],
  "craft": [],
  "beauty": []
}
```

- `styles` 至少需要一个根节点；`modes` 可选。每条轴独立求值：0 个根成立为未定，恰好 1 个为命中，多于 1 个为冲突（记录日志且不应用主线效果）。`craft_slots` 默认 2、`beauty_slots` 默认 1；匹配的条目按声明顺序填满槽位，其余标记为超限。已激活美感条目的 `scenery` 累加得到派生的风景值。
- `sampling`（可选）配置设施扫描器的滞回与探针范围：`stable_samples`（1–64，默认 2）是风格或模式结果改变后需要连续保持多少轮采样才替换已确认结果；`probe_reach`（0–64，默认 4）与 `cover_height`（0–256，默认 12）决定扫描器在设施周围与上方查看的距离。
- `when` 支持 `all`、`any`、`none` 数组（不允许任意表达式），可声明 `scope` 为 `self`（默认）或 `linked`；叶条件用一个 `metric` 搭配 `at_least`、`at_most`、`above`、`below` 或 `equals`，并可要求 `min_sample` 个样本。未知指标或样本不足时条件无法成立，并输出到诊断。节点、工艺、美感条目省略 `when` 时视为恒成立。
- 风格节点声明 `style`，模式节点声明 `mode`，二者必须且只能声明一个。`parent` 默认指向所属根节点，且必须留在同一轴内；先检查等级门槛 `min_grade`（0–2）和父节点是否激活，再检查条件。`requires_mechanism` 中未就绪的机制会使条目处于「机制未就绪」状态且不贡献任何效果。
- 效果由 `stat`（已注册的设施效果键）搭配一个 `add` 或 `multiply` 以及可选 `scope` 组成；省略作用域默认全设施。显式作用域包括 `{"type":"parcel","role":...,"id":...}`、`{"type":"cell","predicate":...,"covered":...,"understory":...}`、`{"type":"entity","role":...,"id":...}` 与 `{"type":"work","id":...}`。效果查询只返回作用域匹配当前上下文的效果，子区、格、实体或工作作用域不会泄漏到其他上下文或设施级查询。
- 风格根或模式根还可以声明 `effects` 与由具名有限数值组成的 `attributes` 对象。根效果只在该根命中时应用，与节点效果相同；属性是供所属设施读取的结构化数值（矿场读取 `attributes.attendance`，不再通过风格 ID 字符串判断）。
- 矿场档案 `folkways_vanilla:mine` 同时求值两条独立轴：风格（木作/机动）与模式（井巷/露天）。阈值、节点条件与到场属性都在档案中配置。其 `parameters` 还可设置 `mine.output.cycle_ticks`（2400）、`mine.output.cooldown_ticks`（200）、`mine.output.max_units`（64，clamp 到 1–65536）、`mine.output.size_reference_cells`（64）、`mine.output.size_factor_min`（0.5）、`mine.output.size_factor_max`（2.0）、`mine.resident.attendance_default`（1）与 `mine.resident.attendance_radius`（8.0），每个都可省略并回退到括号里的值。矿场指标读取 `folkways_vanilla:building/mine/{wood_structure,ore,access,work_rock,smelt_station,fuel,lamp}` 方块标签与 `folkways_vanilla:building/mine/ore_items` 物品标签。
- 钓鱼台档案 `folkways_vanilla:fish` 包含两条互斥风格：`clear_fishing`（钓位不超过两个、有遮荫钓位或座位、没有分拣/加工标记）与 `fishery_work`（钓位三个及以上，或有任意分拣/加工标记）；两者都不成立为未定。风格节点包括清钓下的 `scenic`，以及渔作下的 `continuous_spots`、`sorting` 与 `preserving`。工艺条目为 `deep_water`、`flowing`、`night_fishing` 与 `lamp_shadow`；美感条目为 `water_pavilion` 与 `curved_bank`。钓鱼台指标统计水面格、水深与深水面积、水面开阔度、活水方块、可向水面抛竿的干燥钓位、遮荫、座位、护栏、灯具、告示牌、装饰、存储容器与分拣/保存站点；阈值和夜间时段都在档案参数中配置。工作作用域效果经 M16/M21 只作用于钓鱼工作，美感风景值为设施级；分拣与鲜坊依赖 W30 的 M14。
- 内置效果键：`folkways_core:primary_output_count`（分数，设施上限 +0.40）、`folkways_core:high_tier_chance`（分数，+0.10）、`folkways_core:premium_chance`（分数，+0.10）、`folkways_core:scenery`（点数，只接受 `add`，上限取配置）。加法求和、乘法按 1 为基准相乘、合计 clamp 到 0 与该键上限之间；`scenery` 不接受 `multiply`，效果值不得为负。未知键会拒绝整个文件；其他模块可用 `FacilityEffectKeys.register` 注册扩展键。
- 未知字段、未知 ID、无效引用与越界数值都会拒绝整个文件。上限：8 个风格根、8 个模式根、128 个节点、16 个工艺、16 个美感、条件深度 8、每个 `when` 最多 64 个条件、每个条目最多 8 个效果。

**饲料档案**

饲料配方与放牧投料系数表放在 `data/<ns>/folkways/feed/<name>.json`，随世界加载和 `/reload` 重载；校验失败的文件会在日志中报告并跳过。除保留名 `config.json` 外，每个文件都是一份物种食性档案：`animal` 指定实体类型，或用 `fallback: true` 标记唯一一份无档案物种的兜底；`feeds` 列出 1–16 个物品选择器（`minecraft:wheat` 或 `#命名空间:标签`）；`daily_demand` 是该物种每头每游戏日的饲料需求。`config.json` 保存栏舍投料表，其中两个表键都是**必填**：`delivery_coefficients`（1–32 档）按阈值递增、系数不升的顺序列出 `{min_grazing_cells_per_head, coefficient}` 档位，栏舍按「草场格数 / 头数」取达到的最低档，草场越大设施投料占比越低，且每一档都必须写出两个键；`shortage_output_floor`（0–1）为完全缺料时主产出保留的最低比例。缺少任一键或写出未知键的 `config.json` 会整份拒收：记录在日志与 `FeedProfiles.diagnostics()`（诊断码 `invalid_feed`）中，并改用内置表（档位 0/1.0、2/0.75、4/0.55、8/0.35，最低比例 0.25，草量 1.0/0.5）。`forage` 设置草场草量模型：`capacity_per_cell` 是位于 `folkways_vanilla:grazeable` 方块标签内的每个可放牧格能容纳的草量，`regrowth_per_cell_per_day` 是每游戏日每格恢复的草量；该对象可以省略，省略时默认 1.0 与 0.5，但一旦写出则两个子键都必填。

栏舍按游戏日结算一次饲料账本，喂料经由设施自身的喂料点位与喂料任务打通：`FacilityFeedTask` → `FacilityFeedPoint` → `FacilityFeedStore` 从栏舍范围内已有的物品存储方块（箱子、木桶、保险库及其他可用物品端口）取走当日设施投料需求份匹配饲料，记录草场供料与实际设施投料；缺料时主产出数量在最低比例与满额之间缩减。供料顺序为草场优先：`delivery_coefficients` 的系数仍决定草场目标份额 `每日需求 × (1 − 投料系数)`，但栏舍只采食草量库存里实际有的部分，因此设施投料需求为 `ceil(每日需求 − 实际草场供料)`——草量充足时与原来的 `ceil(每日需求 × 投料系数)` 完全一致，草量不足时设施需要补得更多。每个栏舍每游戏日至多扫描一次（绝不每 tick 或每次 sweep 扫描）草场 Parcel 内位于 `#folkways_vanilla:grazeable` 方块标签的格子；容量 = 可放牧格数 × `capacity_per_cell`，随后加上一天的恢复量（每格至多 `regrowth_per_cell_per_day`，不超过容量）、扣掉当日草场采食量，库存永不为负。同一游戏日内重复刷新复用已结算的读数；新增的可放牧格从满草开始，失去的格子从容量中裁掉；草量库存随殖民地存档保存并在读档时恢复。两种来源都缺料时不会致死、不会吞掉其他库存物品、也不会出现负库存。全程不新增任何方块、方块实体、容器或物品；栏舍卡片上的投喂按钮会把玩家手中的饲料存入栏舍范围内既有存储方块。

栏舍卡片显示饲料需求、已摄入、草场供料、草料库存/容量与可放牧格数、草场每日需求、可放牧天数（草量库存 ÷ 草场每日需求，无需草场供料时单独显示）、设施投料/需求、仓储饲料（含其中精品数量）、仓储可支撑的设施投料天数（草场已满足时显示不限）、设施仓储与草场的来源拆分、栏舍当日实际使用的饲料品质（普通/精品）、精品饲料保底是否生效以及是否已喂饱。

只有位于 `folkways_vanilla:premium_feed` 且带有已注册、且其饲料保底适用于动物产品的品质组件的物品堆才计为精品饲料；精品饲料仍是带品质组件的普通饲料，没有单独物品。栏舍当日实际取用为正且取用的全部单位都是精品时账本才记录精品；混入普通饲料或没有投料则记录普通。品质随账本保存，读档后保持一致。

账本当日记录为精品饲料时，该栏舍的 `QualityFeedRule` 保底生效：该栏舍动物主产出的每一个单位必为精品，绕过设施精品概率判定与常规物品资格标签（因此羊毛等动物产品同样覆盖）。混入普通饲料、没有投料或精品饲料耗尽都会结束保底；普通饲料不会触发保底。保底只改变该栏舍主产出的品质——产物数量与掉落不变，不同栏舍互相独立——并由账本中持久化的品质推导，读档后保持一致。

对栏舍饲料仓储的自动化存入（漏斗、物品管道及其他物品处理器能力）按设施加门禁：只放行带 `folkways_vanilla:animal_feed` 标签的物品，人食会被过滤掉；玩家直接操作容器不受限制。

```json
{
  "schema_version": 1,
  "animal": "minecraft:cow",
  "feeds": ["#folkways_vanilla:animal_feed/forage", "#folkways_vanilla:animal_feed/grain"],
  "daily_demand": 4.0
}
```

`config.json`：

```json
{
  "schema_version": 1,
  "delivery_coefficients": [
    {"min_grazing_cells_per_head": 0.0, "coefficient": 1.0},
    {"min_grazing_cells_per_head": 2.0, "coefficient": 0.75},
    {"min_grazing_cells_per_head": 4.0, "coefficient": 0.55},
    {"min_grazing_cells_per_head": 8.0, "coefficient": 0.35}
  ],
  "shortage_output_floor": 0.25,
  "forage": {"capacity_per_cell": 1.0, "regrowth_per_cell_per_day": 0.5}
}
```

**牧场幼畜**

牧场幼畜调参只有一个固定文件 `data/folkways_vanilla/folkways/pasture/config.json`，随世界加载与 `/reload` 读取。它不读其他
命名空间：数据包只能通过提供同一个资源 ID 来替换它。`schema_version`（1）可选；`calf` 必填，且必须同时写出
`growth_multiplier`（有限且大于 1.0 的数，默认 1.5）与 `auto_move_adults`（布尔值，默认 true）。未知键会被拒绝。校验失败只记
一条警告并回退默认；与其他调参文件不同，它没有 diagnostics 列表，`/folkways debug diagnostics` 不会显示它。

```json
{
  "schema_version": 1,
  "calf": {"growth_multiplier": 1.5, "auto_move_adults": true}
}
```

机械与自动化接口的机械规则放在 `data/<ns>/folkways/machine/<name>.json`，随数据包重载；校验失败的文件会记录日志并跳过。每个文件配置一个由 `provider` 指定的机械提供器：`enabled` 开关该提供器的指标、工作声明与状态；`automation` 标记其机械是否无人值守运行；`work_area_reach`（0–16，默认 1）为执行部件朝前的工作区格数；`weights` 按 `power`、`transmission`、`actuators`、`work_area` 缩放四项机械指标（默认各 1.0）。查询机械工作、状态或指标不会产出物品、改动方块或改变工作速度。原版提供器 `folkways_vanilla:vanilla` 以较低权重读取 `folkways_vanilla:building/mechanical` 标签（含 `power`、`transmission`、`actuators` 子标签）中的方块且不声明任何地块工作；可选 Create 提供器 `folkways_core:create` 以全权重读取动力部件，并为其钻头、锯、收割机与犁按匹配的地块角色声明采矿、伐木、收获与翻耕。

```json
{
  "schema_version": 1,
  "provider": "folkways_vanilla:vanilla",
  "enabled": true,
  "automation": false,
  "work_area_reach": 1,
  "weights": {"power": 0.5, "transmission": 0.5, "actuators": 0.5, "work_area": 0.25}
}
```

生活预设档位是玩家选择殖民地「有多热闹」的唯一入口：在游戏设置页切换安静 / 生活 / 繁华，存为 `folkways_core-server.toml` 的 `[living] lifePreset`，默认生活。档位不是第二套系统、也不自带数值，它只决定一组既有字段在数据包未写出该字段时取什么值，因此每个字段仍可被数据包单独覆盖。档位决定的是街道人流层的 `base_density` 与 `scenery_weight`、共享指标字段 `local_radius`，以及 `folkways/metric/mood.json` 的 `scenery` 与 `leisure` 两个心情来源：

| 档位 | `base_density` | `scenery_weight` | `local_radius` | `scenery` 心情 | `leisure` 心情 |
|---|---|---|---|---|---|
| 安静 `quiet` | 0 | 0 | 0 | 关闭 | 关闭 |
| 生活 `life`（默认） | 0.4 | 100 | 16 | 开启，强度 5.0，指数 0.0–0.1 | 开启，强度 3.0，指数 0.0–0.1 |
| 繁华 `bustling` | 1.0 | 100 | 16 | 同生活 | 同生活 |

任何档位都不会打开关系摩擦、Exclusive 挂钩、居民话题或偏好，也不依赖 Talk：它们各自保持自己数据文件写的内容。切换档位会用上一次数据包重载留下的文件重新解析，不留残留，切回安静即完全恢复安静档的取值。繁华档让每段道路无论旁边风景如何都出行人，直到人流层自身的分段与行人预算上限（256 / 128），绘制成本更高；重新选择生活档即可直接回退。首次打开游戏设置页时会提示当前是哪个档位以及可以切换。

统一设施指标读取层的调参文件放在 `data/<ns>/folkways/metric/config.json`，随数据包重载；校验失败的文件会记录日志、保留在 `FacilityMetricSettings.diagnostics()`（诊断码 `invalid_metric_config`）中并跳过。引擎输出 `LEISURE` 与 `SCENERY` 两个互相独立的指标，共用同一套推导与同一份配置；共享字段均可省略：`local_radius`（生活档与繁华档为 16，即一个道路分段，使道路旁的设施能覆盖该分段的采样点；安静档为 0，只读取同一锚点上的来源；数据包未写出时由生活预设档位决定）、`local_top_n`（整数，默认 1）、`distance_exponent`（默认 1）、`repeat_decay`（0–1，默认 0，同一来源家族只计最强一个）、`diversity_weight`（默认 0）与 `display_scale`（默认 100，0–1 的值按 ×100 展示）。可选 `ceilings` 按指标 id 配置正数上限：`leisure` 默认 100，`scenery` 未显式设置时继续跟随 W11 设施效果配置的风景上限。读取值按指标从显式发布的来源按需推导（生产设施来自 `folkways_core:scenery` 效果键；场馆证据与词条按指标分入），在来源或配置变化前按指标缓存，不写入存档。同一来源 id 可在两个指标表中各自独立存在，互不覆盖。

```json
{
  "schema_version": 1,
  "local_top_n": 1,
  "distance_exponent": 1.0,
  "repeat_decay": 0.0,
  "diversity_weight": 0.0,
  "display_scale": 100.0,
  "ceilings": {
    "leisure": 100.0
  }
}
```

街道人流调参文件放在 `data/<ns>/folkways/street_crowd/config.json`，随数据包重载；校验失败的文件会记录日志、保留在 `StreetCrowdSettings.diagnostics()` 中并跳过。该计划只读取既有 W37 路线几何、已建成道路自身的标记与街区图集街道，风景只读取统一 W46 `FacilityMetricField` 的 `SCENERY` 指标；不修改居民寻路图、工作、产出或风景值。所有字段均可省略；数据包未写出的字段跟随生活预设档位，其余字段保持各自默认：`base_density`（生活档 0.4，低于 16 格分段出现 1 个行人所需的 0.5，裸街保持安静；繁华档 1.0；安静档 0）、`min_density` 0、`max_density` 1、`scenery_weight`（生活档与繁华档 100，把该分段的局部风景读数换算成它承载的行人；安静档 0）、`footfall_weight` 0、`width_bonus` 0、`tier_bonus` `{}`、`environment_enabled` false 且 `day_ratio`/`night_ratio`/`rain_ratio`/`snow_ratio` 均为 1、`scenery_samples` 1、`footfall_enabled` true 且 `footfall_radius` 0、`footfall_cap` 1、`segment_length` 16（8–16）、`reduced_ratio` 0.5、`max_segments` 256、`max_walkers` 128、`render_distance` 64。选择安静档即把 `base_density` 与 `scenery_weight` 设回 0，任何调参都不会产生行人。每段密度为 `clamp(base_density × widthFactor × (1 + scenery_weight × S + footfall_weight × F), min, max) × E × P`，其中 `P` 对 NORMAL 为 1、REDUCED 为 `reduced_ratio`、NONE 为 0，`target = round(density × 该段长度 / 16)`。每条派生道路或街区都有卡片，其 `street_crowd` 选项把 NORMAL、REDUCED 或 NONE 存入殖民地稀疏策略袋；在路线几何出现前就已建成的旧道路仍会列出并标明不可解析原因，但不绘制行人。

```json
{
  "schema_version": 1,
  "min_density": 0.0,
  "max_density": 1.0,
  "footfall_weight": 0.0,
  "segment_length": 16,
  "reduced_ratio": 0.5,
  "scenery_samples": 1,
  "footfall_enabled": true,
  "footfall_radius": 0.0,
  "footfall_cap": 1.0,
  "width_bonus": 0.0,
  "tier_bonus": {},
  "environment_enabled": false,
  "day_ratio": 1.0,
  "night_ratio": 1.0,
  "rain_ratio": 1.0,
  "snow_ratio": 1.0,
  "max_segments": 256,
  "max_walkers": 128,
  "render_distance": 64.0
}
```

居民设施工作状态的调参文件放在 `data/<ns>/folkways/work_assignment/config.json`，随数据包重载；校验失败的文件会记录日志、保留在 `WorkAssignmentSettings.diagnostics()` 中并跳过。字段均可省略：`priority_tier_steps`（整数，默认 1）是居民的「优先」状态在候选排序中降低多少档工种优先级；`dedicated_resident_limit`（整数，默认 1，0 表示禁用专属）是单个设施最多可设为专属的居民数。两者都不改变工作速度、产出、工种权限或个人需求；「不处理」与「只处理」直接过滤候选，设施白名单、黑名单与专属只进一步缩小候选范围。修改该设置不会清理已保存的设施政策。

```json
{
  "schema_version": 1,
  "priority_tier_steps": 1,
  "dedicated_resident_limit": 1
}
```

指标心情来源的调参文件放在 `data/<ns>/folkways/metric/mood.json`，随数据包重载；校验失败的文件会记录日志、保留在 `FacilityMetricMoodSettings.diagnostics()`（诊断码 `invalid_metric_mood_config`）中并跳过。顶层 `leisure` 与 `scenery` 两个对象分别独立配置两个指标的心情原因，字段相同且均可省略：`scope`（只能是 `region`，使用区域/聚落指标指数而非局部值）、`enabled`、`strength`（最大心情加成点数，非负）与 `index_min`、`index_max`（将指标指数线性映射到 0..strength，并钳制在区间内）。数据包未写出的字段跟随生活预设档位：生活档与繁华档的 `scenery` 开启且强度低（`enabled` true、`strength` 5.0、`index_min` 0.0、`index_max` 0.1），因此区域风景指数变化会改变居民心情，`leisure` 开启且更温和（`enabled` true、`strength` 3.0、`index_min` 0.0、`index_max` 0.1）；安静档两者都关闭（`enabled` false、`strength` 0.0、`index_min` 0.0、`index_max` 1.0）。随包文件不写出这些字段，由当前档位决定。把某个指标的 `enabled` 设为 false 或 `strength` 设为 0 即彻底关闭该原因。来源只在既有心情刷新节奏读取已缓存的区域指标指数，不新增扫描器；心情贡献只取非负值（轻微正面，无默认惩罚），关闭或没有数据时返回 0 且不触碰心情。两个原因保留为独立的 `scenery` 与 `leisure_venue`，不合并成一个数值；`leisure_venue` 不与居民个人 `leisure` 原因冲突。只读的 `SceneryQualitySignal`（core 风景读取层 API）只读取 `SCENERY` 指标，仅为未来居民素质系统预留，不落盘、不参与任何结算。`LeisureFamilies` 只读取 `folkways/leisure/` 目录；心情调参位于独立的 `folkways/metric/mood.json`，不会被解析为休闲家族。

随包文件不写出任何档位字段，由生活预设决定：

```json
{
  "schema_version": 1
}
```

数据包写出某个字段时该字段在任何档位下都保持自己的值；整对写出即钉住安静档的取值：

```json
{
  "schema_version": 1,
  "leisure": {
    "enabled": false,
    "scope": "region",
    "strength": 0.0,
    "index_min": 0.0,
    "index_max": 1.0
  },
  "scenery": {
    "enabled": true,
    "scope": "region",
    "strength": 5.0,
    "index_min": 0.0,
    "index_max": 0.1
  }
}
```

居民社交关系三轴（M24）的调参文件放在 `data/<ns>/folkways/social/relationships.json`，随数据包重载；校验失败的文件会记录日志、保留在 `SocialSettings.diagnostics()` 中并跳过。字段均可省略，省略时行为与 W39 之前一致：`worked_together_counts_as_affinity`（默认 true，共事仍计入好感）、`familiarity_enabled`（默认 false）、`friction_enabled`（默认 false），既有朋友/对头/导师阈值 20/20/60 与倍率 1.03/0.97/1.15 不变。内置文件取保守档：共事从好感剥离且只计入熟识（`familiarity_threshold` 12 对应 3 次有效共事、`familiarity_work_speed` 1.02），摩擦默认关闭（`friction_threshold` 8、`friction_window_ticks` 24000、`friction_work_speed` 0.98），朋友/对头/导师倍率保持；`companion_threshold` 默认 60。所有关系值都由既有 `Mood.Memory` 按需派生，不新增关系表或持久化字段、不在加载或每 tick 全量重算；正/负工作修正各最多取最大一个且不叠乘，只作用于双方当前正在做的同一份工作。校验失败记录在 `SocialSettings.diagnostics()`（诊断码 `invalid_social_settings_config`），无效文件跳过并回退默认。

设施偏好与厌恶（M25）的调参文件放在 `data/<ns>/folkways/social/preferences.json`，随数据包重载；校验失败的文件会记录日志、保留在 `ResidentPreferenceSettings.diagnostics()` 中并跳过（诊断码 `invalid_preference_settings_config`）。字段均可省略，省略时取最保守一档（不抽取偏好、不改变心情、不发送面板区块）：`enabled` 为总开关；`initial_likes` 与 `initial_dislikes`（0 或 1）决定按居民 UUID 从已注册生产设施类型（`FacilityCatalog` 生产类别）中确定性抽取的永久偏好数量；`dislike_enabled` 独立关闭所有厌恶相关的抽取、心情与展示；`like_mood`（非负）与 `dislike_mood`（非正）是在对应设施类型工作时的心情来源强度；`temporary_enabled`、`temporary_days`、`temporary_chance`、`temporary_duration_days`、`temporary_like_weight` 与 `temporary_dislike_weight` 控制临时偏好，只在日边界且连续在同类设施工作达到配置天数后按低概率判定；`panel_enabled` 决定是否在居民读数中附加偏好摘要与条目。偏好只增加名为 `preference` 的心情来源（不直接改工作速度或产出，心情本身仍按既有公式间接影响工作速度），按需派生或按事件更新，不在加载或每 tick 全量重算；临时偏好作为可选字段随居民生活状态保存，旧存档缺失该字段时视为没有临时偏好。内置文件全部开关关闭、数值为 0。

Exclusive 专属社交挂钩（M26）的调参文件放在 `data/<ns>/folkways/social/exclusive.json`，随数据包重载；校验失败的文件会记录日志、保留在 `ExclusiveHookSettings.diagnostics()` 中并跳过（诊断码 `invalid_exclusive_settings_config`）。它只消费居民端 Exclusive 分配提供的只读 `ExclusiveBinding`（M32/W57），不读取设施端白名单、黑名单或专属居民准入，也不改变工作分配；无绑定或开关关闭时完全休眠、不改变任何居民。字段均可省略，省略时取最保守一档（不产生额外效果）：`focus_enabled`（默认 false）与 `focus_work_speed`（默认 1.0，启用时须大于 1.0）仅在居民正在做绑定设施的工作时提供可选的工作速度专注修正，并与朋友/搭档正向修正取最大值而不叠加；`isolation_enabled`（默认 false）、`isolation_threshold_ticks`（默认 0，启用时须大于 0）与 `isolation_mood`（默认 0，启用时须为负）仅在绑定设施工作时且距最近一次交谈记忆超过阈值时提供可选的独立 `isolation` 心情来源。不新增持久化字段或工作调度，出厂文件全部开关关闭且数值为中性。

居民话题与发言（M29）的调参文件放在 `data/<ns>/folkways/social/topics.json`，随数据包重载；校验失败的文件会记录日志、保留在 `SocialTopicSettings.diagnostics()` 中并跳过（诊断码 `invalid_social_topic_settings_config`）。所有阈值、概率、权重与开关都数据化，字段均可省略且省略时取最保守一档：`enabled`（默认 false）、`chance`（0）、`fact_ttl_ticks`（0）、`max_facts_per_source`（0）、`repeat_cooldown_ticks`（0）、`replies_enabled`（false）、`reply_chance`（0）、`language`（`*`）、`topic_weights`、`tone_weights`、`preference_weight`（0）与 `familiarity_weight`（0），以及可选的 `schema_version`（1）。事实只在既有交谈事件触发时按需派生，来源为内存中的 `ColonyTopics` 记录、双方当前工作与说话者当前心情理由；不在加载或每 tick 全量重扫，不保存 heard/来源/传播路径或知识表，不新增持久化字段。取句按 `(话题, 口吻, tone, 语言)` 预设池进行：参与者、未参与者与个人点评口吻不混池，池空则跳过而不实时造句，同一说话者与池的上一句只做内存级避免连续重复。`preference_weight` 与 `familiarity_weight` 可选取只读使用 W40 偏好与 W39 熟识作为愿聊的软权重，不改变两者语义。内置文本来源在可选 Talk 宿主中复用既有 talk 模板；设施近况文本池由 W45 预设文本库登记（见下），工作形式话题保持静默。出厂文件全部开关关闭且数值保持最保守默认。

设施近期记忆（M27）的调参文件放在 `data/<ns>/folkways/facility_memory/config.json`，随数据包重载；校验失败的文件会记录日志、保留在 `FacilityMemorySettings.diagnostics()` 中并跳过（诊断码 `invalid_facility_memory_config`）。所有模式、上限、TTL、权重与合并窗口都数据化，字段均可省略且省略时取出厂最保守一档：`schema_version`（1）、`mode`（`off`、`panel`、`panel_and_talk` 或 `gentle_link`，默认 `panel_and_talk`）、`max_events`（8–16，默认 12）、`idle_after_ticks`（默认 24000）、`gentle_link_hints`（默认 false）、`tracked_facility_kinds`（五座生产设施 `folkways_vanilla:farm`、`pasture`、`mine`、`fish` 与 `forestry`），以及 `busy`、`idle`、`incident`、`output`、`staff`、`custom` 各类别的 `enabled`、`ttl_days`（2–5）、`weight`（>= 0）与 `merge_window_ticks`（>= 0）。未安装可选 Talk 宿主时 `panel_and_talk` 与 `gentle_link` 自然退化为 `panel`，面板仍可见，配置模式与生效模式始终一并报告。每个殖民地在自己的 kept 包中以设施 UUID 为键保存有界的设施事件环：同设施、同类别、同来源的短窗口事件合并，类别按 TTL 淘汰，超过 `max_events` 时裁剪最旧条目，旧版本或缺失版本的条目按空读取，设施移除时清理其条目，新 UUID 不继承。事件只带类型化字段（类别、语气、来源、时间、严重度、次数、参与者与可选的类型化细节 ID），不含自由文本，只通过 `FacilityMemorySink` / `FacilityMemorySource` 或按需工作活动上报，不在加载或每 tick 全量重扫。忙碌与空闲由真实工作活动低权重推导；事件（incident）无来源不生成；产出不接 M21 并说明需要产出基线；职员说明没有可靠来源；`FacilityMemoryStatus` 解释每个类别的来源与原因。只有五座被跟踪的生产设施会在卡片上追加一行近况短句，由该设施唯一的 W45 activeTag 按需从设施卡中性预设池取句（见下）；没有 activeTag、未跟踪类别与风景/休闲场馆保持空白，不编造假状态。唯一新增的持久化数据是可选 kept 包条目：存档格式升到版本 28 并只带一个空迁移步骤，缺少该条目的存档按空记忆读取。

设施近况闲聊（M28）的调参文件放在 `data/<ns>/folkways/facility_memory/talk.json`，随数据包重载；校验失败的文件会记录日志、保留在 `FacilityMemoryTalkSettings.diagnostics()` 中并跳过（诊断码 `invalid_facility_memory_talk_config`）。字段均可省略且省略时取出厂最保守一档：可选 `schema_version`（1）、`enabled`（默认 false）、`chance`（默认 0，启用时必须大于 0 且不超过 1）、`cooldown_ticks`（默认 0，启用时必须大于 0）与 `weight`（默认 1.0，有限且 >= 0）。近况投影只读，仅在既有交谈事件触发时按需派生，不在加载或每 tick 全量重扫：`FacilityMemoryTopic` 暴露五座被跟踪生产设施的有界存储事件，`FacilityMemoryBridge` 将其交给 W42 的既有事实/口吻/文本池/桥接通路，不另造发言系统，不新增网络包或协议字段。每次交谈最多提及一条设施近况；同设施遵守内存级冷却，且 `ColonyTopics` 中该设施的近期事件会去重该提及；不要求靠近设施。存在池句时，参与者按 W42 选择的第一人称口吻发音，未参与者使用听说口吻，文本池不混用；无池句时默认模板的设施近况分支保持静默，不实时造句也不回退到通用模板。没有真实近况就不说话，也不靠听说编造；不保存 heard 状态、传播链或居民知识表，不新增持久化字段。可选 AI 提示词只接收结构化事实（设施名、activeTag 标签状态、相对时间与来源类别），受现有 Talk AI 设置约束，关闭 AI 时不发送任何内容。W42 话题权重与 W39/W40 的只读熟识、偏好提示可小幅缩放愿聊权重，不改变两者语义。未安装可选 Talk 宿主时不做气泡并正常退化。

设施 activeTag 映射与预设文本库（W45）的映射文件放在 `data/<ns>/folkways/facility_memory/tags.json`，随数据包重载；校验失败的文件会记录日志、保留在 `FacilityTagSettings.diagnostics()` 中（诊断码 `invalid_facility_tag_config`）并跳过，当前回落为出厂默认。文件只含数据：可选 `schema_version`（1）、将记忆类别 ID（`busy`、`idle`、`incident`、`staff`、`custom`）映射到已有状态的 `kind_states`，以及将类型化细节或工作 doing ID 映射到已有状态的 `detail_states`；省略字段保留出厂映射。出厂映射先按事件 detail、再按事件类别取状态，并把真实工作 doing `folkways_vanilla:planting` 映射到 `planting`、`harvesting` 映射到 `harvest`、`replanting` 映射到 `replanting`、`logging` 映射到 `logging`，下方三个真实细节来源映射到同名状态。每座被跟踪设施同时只有一个 activeTag：新鲜的特定事件或当前真实工作活动优先于 busy/idle 兜底，正在工作的设施兜底为 busy，没有任何标签的设施保持空白且不被提起。activeTag 解析只读且按需，不写存档、不新增持久化字段，DataVersion 保持 28。真实上报来源为牧场每日饲料账本（`folkways_vanilla:pasture_feed`，结算日未吃饱时 detail 为 `feed_low`）、矿场周期真实高阶产出（`folkways_vanilla:mine_output`，detail 为 `rich_vein`）与带高阶单位的设施钓鱼渔获（`folkways_vanilla:fish_catch`，detail 为 `good_catch`，参与者带钓者）；农场播种/收获与林场补植/采伐来自当前居民真实工作 doing。`slow_catch`、`calf_boom`、`just_repaired`、`staff_change` 与 `incident` 保留出厂文案与映射，但本轮没有真实来源，永不触发；只有当未来有已注册来源上报对应记忆类别或 detail 时，`incident` 与 `staff_change` 才会触发。出厂文本库把预设文本库 v0.4 登记进既有 W42/W44 文本池通路：五座生产设施 × 六状态 × 三视角（设施卡中性、参与者第一人称、未参与者听说）× 三条 = 270 条，键为 `folkways.facility_text.<facility>.<state>.<card|participant|heard>.<1..3>`，另有六条通用听者回应，键为 `folkways.facility_text.reply.<1..6>`，四语言（en_us、zh_cn、zh_hk、zh_tw）齐备。设施卡使用中性 CARD 视角，按设施在内存中缓存，直到 activeTag 或配置版本变化才重抽，并避免同标签池连续重复；缺池时保持空白而不实时造句。闲聊文本池不混视角，听者回应从六条通用回应中随机选择，仅有界内存级避免连续重复，不产生 heard 状态、不记殖民话题、不写设施记忆。不新增方块、方块实体、容器、物品或实体注册，不接 M21，工作分配、居民行动、产出、精品率、工作速度、等级、风格、关系与心情均未改变；景观与娱乐场馆不扩写 W45 文案。

休闲设施家族配置放在 `data/<ns>/folkways/leisure/<name>.json`（家族 ID 为 `<ns>:<name>`），随数据包重载；共享的设施指标调参放在 `data/<ns>/folkways/metric/config.json`（`FacilityMetricSettings.diagnostics()`；其中 `ceilings.leisure` 默认 100）。所有休闲设施家族——动物园、水族馆、餐厅、酒馆、茶馆、剧场、浴场与集市——共用这一套模型与这一个目录，不再有独立的景观设施目录或家族类型。校验失败的家族文件会记录日志、保留在 `LeisureFamilies.diagnostics()`（诊断码 `invalid_leisure_family`）中并跳过。家族声明 `schema_version`（1）、`family`（必须与文件 ID 一致）、`implemented`（默认 false）、`name`（翻译键）、可选 `tags`、`scan_margin`（整数，默认 0）与 `evidence` 规则（`id`、`name`、`kind` 为 `block` 或 `entity`、`match` 为方块或实体 ID、`at_least`、`weight`、`required` 默认 false），以及可选 `traits`。没有 `scenery_source` 开关：未知的顶层键会被拒绝，风景只来自家族的 `scenery` 词条效果。可选 `traits` 是可叠加词条线数组：每条线含 `id`、`name`（翻译键）、`stack`（默认 false：同线只取最高已解锁层级生效；true 时该线所有已解锁层级叠加）与 `levels`；每级含 `tier`（整数 >= 1）、`name`、`condition` 以及可选的有限数值 `effects` 对象（`leisure` 加入 LEISURE，`scenery` 加入 SCENERY）。条件为纯数据条件树：阈值写作 `{"metric", "name", "at_least"}`，组合写作 `{"all": [...]}` 或 `{"any": [...]}`。所有阈值都在文件内，条件读取该家族已经统计的证据计数。所有词条线独立求值、可同时解锁（无互斥槽位、主风格、等级或升级轨道），只有生效层级（每条线最高已解锁层级，或 `stack` 为 true 时该线所有已解锁层级；不同线始终叠加）贡献效果。每一级（无论已解锁或未解锁）都保留达成条件、当前值、目标值与缺失项，供卡片悬停数据与统一设施详情壳层展示。证据只在读取休闲卡或详情时按需统计，并复用既有方块监听缓存；被识别的设施以自身家族与来源 ID 把满足的证据分与 `leisure` 词条效果发布到 `LEISURE`（不与生产设施来源合并），其本设施风景值（生效的 `scenery` 词条效果；没有生效风景词条时为 0）与所有生产设施共用同一套 `FacilityScenerySources` 发布/移除通路写入 `SCENERY`（仅按贴路可达比例缩放），值不大于 0 时不登记 `SCENERY` 来源；两个指标互不求和，同一设施可同时展示休闲值与风景值。卡片上的 `unreachable` 行是通用规则：只有该设施有风景贡献但无道路可达时才显示。已实现的家族至少需要一条必需规则；保留家族不含证据规则，且永远不会被识别或求值。出厂目录共 12 个家族，其中 8 个已实现并在运营设施目录中登记为休闲设施（统一由 `folkways_vanilla:leisure` 殖民地 enrollment 持有），与 Kaleidoscope Tavern/Cookery 及住宅休闲房间保持区分：`folkways_vanilla:zoo` 与 `folkways_vanilla:aquarium`（保留风景词条效果），以及 `folkways_vanilla:restaurant`、`folkways_vanilla:public_tavern`、`folkways_vanilla:tea_house`（茶馆 / 咖啡馆）、`folkways_vanilla:theatre`（剧场 / 音乐台）、`folkways_vanilla:bathhouse`（浴场 / 温泉）与 `folkways_vanilla:fairground`（集市 / 游乐场）；后六者只携带保守的 `stack` false 词条线，每级的生效效果为 `leisure` +1 与 `scenery` +1。`folkways_vanilla:botanical_garden`、`folkways_vanilla:museum`、`folkways_vanilla:observation_tower` 与 `folkways_vanilla:plaza` 为保留的纯数据家族，仅带数据展示用词条。所有阈值、权重与条件都写在其数据文件中，出厂取最保守一档（没有证据时不识别、不加任何分、不激活任何词条）；读数按需派生并缓存、不写入存档。休闲设施只保留只读的 `FacilityMetricField` LEISURE 与 SCENERY 指标供未来 M23/W38 道路人流接入：未接入任何道路人流，不填占位假数据，不新增方块/方块实体/容器/物品/实体，也不新增持久化字段。未来的服务/餐饮接口以核心休闲 API 的只读预留形式提供（`LeisureService` / `LeisureServices`）：默认不注册任何提供方、不加载数据文件、不在启动或每 tick 运行，不实现消耗、库存、点单、菜单价格、货币、职员或顾客，注册表默认为空。核心 API 为 `LeisureFamily`、`LeisureFamilies`、`LeisureEvaluation`、`LeisureSources` 与 `VenueEvidenceRule`（均在 `core.leisure.api`）。

## 调试命令

`/folkways debug`（权限等级 2）从玩法与卡片使用的同一批注册表读取答案，只读查询、不改动世界：

- `diagnostics` 列出上次重载中被跳过或无法读取的建筑、产出、加工、饲料、机械、风景、街道人流与设施记忆配置档案；没有问题时也会明确说明。
- `settings` 打印四项设施效果上限（主产出数量、高阶概率、精品概率、风景值）、每项来自默认值还是 `folkways_core-server.toml` 覆盖值、评级到等级的映射与等级产出加成，以及设施记忆模式与生效模式。
- `profiles` 列出已加载的建筑、产出、加工、饲料与机械档案 ID 与数量。
- `building <id>`、`output <id>` 与 `feed <animal>` 打印一份已加载档案：参数、风格、节点、条目，或食性与栏舍投料配置。
- `scenery` 打印玩家所在方块的局部与区域风景读数（0–1 值与 0–100 展示值）、当前风景配置与参与来源。
- `streetcrowd` 打印当前殖民地在玩家所在维度派生的街道人流计划：当前配置、每条街道的归属、来源、策略、宽度、长度与路段数、不可解析原因，最多 64 行路段密度/目标，以及是否被 `max_segments` 截断。
- `facilitymemory` 打印当前殖民地的设施记忆：配置模式与生效模式、闲聊是否可用、事件上限与空闲阈值，每个类别的开关、TTL、权重、合并窗口、来源可用性与原因，以及每个被跟踪设施的摘要与存储事件。
- `here` 列出覆盖玩家所在方块的殖民地设施及其参数与卡片行。

## 标签

内置标签都没有使用 `"replace": true`，数据包可以直接追加条目。样式和聚落设置中的物品过滤器也接受任意 `#标签`。

**仓库与网络**

| 标签 | 类型 | 作用 |
|---|---|---|
| `folkways_core:store/allowed` | 方块 | 允许普通 `Container` 方块纳入为仓库 |
| `folkways_core:store/refused` | 方块 | 永不作为仓库，优先于所有联动和 `store/allowed` |
| `folkways_core:store/candidates` | 方块 | 客户端提示哪些方块可以纳入 |
| `folkways_core:network_access/take`、`/put`、`/craft` | 方块 | AE2、RS2 或 QIO 设备最多能做什么，再由**设施**中对应的设施卡片收窄（见 [INTEGRATIONS.zh-CN.md](INTEGRATIONS.zh-CN.md)） |

**居民与移动**

| 标签 | 类型 | 作用 |
|---|---|---|
| `folkways_core:no_footing` | 方块 | 居民永远不会站在这些方块上或攀爬它们 |
| `folkways_vanilla:kitchen/appliance_tops` | 方块 | 居民不会站在这些厨具顶部 |
| `folkways_core:climbable` | 方块 | 居民像梯子一样攀爬这些方块 |
| `folkways_core:fast_walk` | 方块 | 居民走在上面更快，因此偏爱这些方块；默认包含常见铺路方块 |

**食物与心情**

| 标签 | 类型 | 作用 |
|---|---|---|
| `folkways_vanilla:resident_food` | 物品 | 聚落食物设置的默认值，由 `resident_food_vanilla`、`_cookery` 和 `_farmers_delight` 组成 |
| `folkways_vanilla:unsafe_food` | 物品 | 永远不会被食用 |
| `folkways_vanilla:fine_meals` | 物品 | 吃到后心情提升 |
| `folkways_vanilla:food_groups/{meat,fish,stew,grain,vegetable,fruit}` | 物品 | 用于心情的饮食多样性；未加标签的食物算作“其他” |
| `folkways_vanilla:animal_feed` | 物品 | 全部动物饲料，由下面四个子标签组成 |
| `folkways_vanilla:animal_feed/{forage,grain,vegetable,treat}` | 物品 | 饲料档案按类别引用的草料/谷物/蔬菜/零食标签 |
| `folkways_vanilla:grazeable` | 方块 | 草场 Parcel 内可提供草料的方块；Java 不硬编码方块或物品列表 |

**精品**

| 标签 | 类型 | 作用 |
|---|---|---|
| `folkways_vanilla:premium_eligible` | 物品 | 可以带有精品的物品，由下面三个标签组成 |
| `folkways_vanilla:premium_ingredient` | 物品 | 烹饪传递品质时检查的食材 |
| `folkways_vanilla:premium_food` | 物品 | 可带有精品的原版食物；食用加成按组件作用在任何可食用物品上 |
| `folkways_vanilla:premium_feed` | 物品 | 栏舍接受、可以带有精品的饲料 |

物品堆上的精品记录在 `folkways_core:quality` 数据组件中；没有该组件即为普通。带有精品的可食用物品直接食用时获得该精品的加成：
饥饿值与饱和度按品质定义缩放并取整，再受玩家食物条上限截断；tooltip 显示同一口径的最终数值。设施产出在发放前逐单位判定精品：
概率为设施等级基线加受限的设施词条增量，只有位于 `folkways_vanilla:premium_eligible` 的物品可能成为精品（已触发精品饲料保底的栏舍是例外：其动物主产出必为精品），判定后拆为普通与精品两类物品堆且总数不变。

**空间与用餐**

空间由数据包的 `folkways/space/*.json` 定义。`region` 为 `enclosed`（从锚点方块标签 `anchor` 找出，功能件标签写在 `needs`）、
`facility`（按 `delegation` 指定绘制的设施种类）或 `excavation`；`serves` 列出受益的工种、活动或用途；`criteria` 列出具名的世界评分项，
可带参数，例如 `{"scorer":"light","minimum":8}`。Vanilla 提供卧室、餐厅、厨房、娱乐、工坊、铁匠铺、农田、牧场、林场、矿场和渔场空间。

| 标签 | 类型 | 作用 |
|---|---|---|
| `folkways_core:housing/{storage,table,lighting}` | 方块 | 房间用途需要的功能件 |
| `folkways_core:field/<场>/<强度>` | 方块 | 局部舒适（`comfort`）与安全（`safety`）场源 |
| `folkways_core:field/noisy_workstations` | 方块 | 在这些方块完成工作会产生临时噪声 |
| `folkways_vanilla:dining/tables` | 方块 | 餐桌。默认为空。栅栏和半砖默认不算餐桌，除非数据包明确标记或模组集成提供支持。 |
| `folkways_vanilla:dining/chairs` | 方块 | 座位；下半台阶始终算作座位 |

**耕作、采集与清场**

| 标签 | 类型 | 作用 |
|---|---|---|
| `folkways_vanilla:weeds` | 方块 | 农田开启清除杂草时清除 |
| `folkways_vanilla:compostable_seeds` | 物品 | 只有带此标签且可播种的物品（默认种子和树苗）才可堆肥 |
| `folkways_vanilla:flowers` | 方块 | 农田开启清除花朵时清除 |
| `folkways_vanilla:tillable_under_weeds` | 方块 | 清除杂草后可以耕地的地面 |
| `folkways_vanilla:soil_to_prepare` | 方块 | 即使原版锄头无法耕作，居民也会将其整理为耕地的天然土壤 |
| `folkways_vanilla:forage` | 方块 | 采集工清理并收获的植物 |
| `folkways_vanilla:fallen_logs` | 方块 | 倒木，`#minecraft:logs` 之外的补充 |
| `folkways_vanilla:fallen_log_decorations` | 方块 | 清理倒木时一并清除的装饰 |
| `folkways_vanilla:husbandry_products` | 物品 | 屠宰时的额外掉落（屠夫专长） |

**战斗**

| 标签 | 类型 | 作用 |
|---|---|---|
| `folkways_vanilla:resident_enemies` | 实体类型 | 居民会主动攻击的生物，包含 `undead_resident_enemies` |
| `folkways_vanilla:patrol_targets` | 实体类型 | 巡逻队视为威胁的非敌对生物 |
| `folkways_vanilla:ignored_resident_enemies` | 实体类型 | 永不攻击，优先于以上两个标签 |
| `folkways_vanilla:luminous_targets` | 实体类型 | 像发光一样容易被发现 |

**建造与修复**

| 标签 | 类型 | 作用 |
|---|---|---|
| `folkways_core:prospectable_minerals` | 方块 | 勘探专长可能找到的矿石 |
| `folkways_core:prospecting_stone` | 方块 | 计入勘探的石头 |
| `folkways_core:field_fence` | 方块 | 田地栅栏可用的材料，也是拆除栅栏时拆掉的方块 |
| `folkways_vanilla:damage_control_excluded` | 方块 | 不记录到修复基准中 |
| `folkways_vanilla:building/mine/{wood_structure,ore,access,work_rock,smelt_station,fuel,lamp}` | 方块 | 矿场风格/模式/节点指标：木结构、矿脉、通道、工作岩面、冶炼站点、燃料与灯具 |
| `folkways_vanilla:building/mine/ore_items` | 物品 | 矿场仓储中的矿石物品，作为探矿节点的矿石存放点证据 |
| `folkways_vanilla:building/fish/{sort_station,preserve_station}` | 方块 | W30 钓鱼台分拣与鲜坊加工站点 |
| `folkways_vanilla:building/fish/{saving_facility,lamp,seat,rail,flower,living_water}` | 方块 | 钓鱼台指标：保存设施与冰、灯具、座位、护栏边界、花卉与活水方块 |

**扩展模组**

| 标签 | 类型 | 作用 |
|---|---|---|
| `folkways_vanilla:cookery_sickles` | 物品 | 森罗厨房联动中用于镰刀收获方式的镰刀 |

Folkways 还会读取 `c:foods`、`c:tools` 和 `c:tools/melee_weapon`。

## 配置文件

服务器设置位于各世界的 `serverconfig/`。前两个文件总会生成，另外四个只在对应联动已安装且启用时才生成
（见[模组联动](INTEGRATIONS.zh-CN.md#关闭联动)）：

- `folkways_core-server.toml`
- `folkways_vanilla-server.toml`
- `folkways_core-create-server.toml` —— 仅安装 Create 时
- `folkways_vanilla-create-server.toml` —— 仅安装 Create 时
- `folkways_core-tacz-server.toml` —— 仅安装 TaCZ 时
- `folkways_core-chiselsandbits-server.toml` —— 仅安装 Chisels & Bits 时

`[living] lifePreset` 选择生活预设档位（`QUIET`、`LIFE` 或 `BUSTLING`，默认 `LIFE`）；同一开关也在游戏设置页，且数据包写出它所决定的字段时以数据包的值为准。

施工限制（`[blueprints]`）、建造工的 `perks.buildingHaste`、铺装路面速度 `navigation.fastWalkMultiplier` 以及 `[districts]` 下的区划设置（含 `maxDistrictCells`，默认 4096 个地面列，即允许给子区设置状态的最大总区面积）位于
`folkways_core-server.toml`。`buildings.scripts` 选择执行哪些建筑建成后脚本（`ALL`、`SERVER` 或 `OFF`），`[scripts]` 限制每次 Starlark 运行可分配的内存。`buildings.tierLevels` 把空间 0–4 评分档映射为对外 0–2 设施等级（默认 0/0/1/1/2），`buildings.levelOutputBonuses` 设置各等级的主产出数量加成（默认 0 / +10% / +20%，与词条共同受主产出 +40% 上限约束）。`[quality]` 设置各设施等级的精品概率基线（`levelBaselines`，默认 0.5% / 2% / 5%）、设施侧概率词条增量上限（`facilityBonusCap`，默认 +10 个百分点）以及所有来源合计上限（`totalCap`，默认 25%）。

### `folkways_vanilla-server.toml`

`perks` 下的列表每级一项；每项必须大于 0 且不超过 16，超出列表长度的等级视为没有修正。

| 段落 | 键 | 默认 | 范围 | 作用 |
|---|---|---|---|---|
| `immigration` | `enabled` | `true` | | 是否让移民在殖民地外聚集 |
| `immigration` | `foodPerResident` | `8` | 1–256 | 每位居民每日口粮；只有仓储食物够（人口 + 1）倍时才接纳新居民 |
| `immigration` | `settlerIntervalTicks` | `2400` | 20–1728000 | 一位移民在空殖民地聚集所需的白天 tick；N 人的殖民地为 (1 + N / 4) 倍 |
| `immigration` | `maxWaitingSettlers` | `5` | 1–64 | 一个殖民地最多等待的移民数 |
| `immigration` | `familyArrivalChance` | `0.2` | 0–1 | 两人都有房有粮时同时接纳两位亲属的概率 |
| `immigration` | `cousinChance` | `0.25` | 0–1 | 亲属对是堂表而非兄弟姐妹的概率 |
| `damageControl` | `disabled` | `true` | | 全局关闭损管；游戏设置页可即时切换 |
| `damageControl` | `maxZoneCells` | `32768` | 1–262144 | 损管区最大格数 |
| `damageControl` | `scanBudget` | `512` | 1–16384 | 每个殖民地每 tick 检查的格数 |
| `damageControl` | `concurrency` | `4` | 1–64 | 一个殖民地同时灭火的居民上限 |
| `zones` | `maxFishCells` | `4096` | 1–262144 | 钓鱼台区最大格数 |
| `zones` | `maxPastureCells` | `1024` | 1–262144 | 牧场最大格数 |
| `zones` | `maxFarmCells` | `4096` | 1–262144 | 农田最大格数 |
| `zones` | `maxForestryCells` | `4096` | 1–262144 | 林场最大格数 |
| `zones` | `maxMineCells` | `4096` | 1–262144 | 矿区最大格数 |
| `zones` | `forestryScanBudget` | `64` | 0–16384 | 每个殖民地每次林场扫描检查的立木格数 |
| `zones` | `forestryMinStanding` | `1` | 0–256 | 采伐后至少留下的立木数 |
| `zones` | `maxGroundworkCells` | `16384` | 1–262144 | 土方框最大格数 |
| `zones` | `maxPatrolPoints` | `32` | 2–256 | 一条巡逻路线最多点击的点数 |
| `zones` | `patrolWardRadius` | `16` | 1–128 | 巡逻者站岗后周围多少格内不再刷怪 |
| `zones` | `patrolWardTicks` | `2400` | 20–72000 | 站岗点保持守护的 tick 数 |
| `sentries` | `maxSentryCells` | `25` | 1–256 | 哨戒区最大格数 |
| `sentries` | `defenderSightRadius` | `32` | 1–128 | 计入警觉、视线高度、目标亮度与观测装备前的基础视距 |
| `sentries` | `sightHeightPerBlock` | `1.5` | 0–8 | 观察者眼睛每高于目标一格增加的视距 |
| `sentries` | `sightHeightLimit` | `16` | 0–64 | 计入视距的最大视线高度差 |
| `sentries` | `darkSightMultiplier` | `0.25` | 0–1 | 目标亮度为 0 时的视距倍率 |
| `sentries` | `darkSightLightLevel` | `4` | 0–14 | 目标亮度不高于该值时套用最暗倍率 |
| `sentries` | `fullSightLightLevel` | `12` | 1–15 | 目标亮度达到该值后黑暗不再降低视距 |
| `sentries` | `observationSightMultiplier` | `2.0` | 1–4 | 背包里带有档案要求的观测物品时的视距倍率 |
| `sentries` | `minimumSightRadius` | `3` | 1–16 | 黑暗中的最小发现距离 |
| `sentries` | `maximumSightRadius` | `128` | 1–128 | 所有发现距离与实体扫描范围的硬上限 |
| `sentries` | `spottedTargetTtl` | `100` | 1–1200 | 一条观察记录的最大存活 tick |
| `sentries` | `maxSpottedTargets` | `128` | 1–4096 | 一个殖民地最多保留的观察记录数 |
| `sentries` | `sentryCallRadius` | `48` | 1–256 | 哨兵到响应巡逻者的最大距离 |
| `sentries` | `sentryCallResponders` | `2` | 1–16 | 每个敌对生物最多响应的巡逻者数 |
| `sentries` | `sentryCallTicks` | `200` | 20–1200 | 一次巡逻调虎离山的最长 tick |
| `crafting` | `refusedRecipes` | 55 个 ID | | 居民永不合成、烧炼或切割的配方，服务器启动时读取；默认是 7 条浪费材料的配方加 16 色 × `minecraft:dye_<颜色>_{wool,bed,carpet}` |
| `perks` | `craftingHaste` | `1/1.15, 1/1.3, 1/1.5` | 每项 > 0 且 ≤ 16 | 工匠的快手 |
| `perks` | `herdingHaste` | `1/1.1, 1/1.2, 1/1.35` | 每项 > 0 且 ≤ 16 | 牧人的快手 |
| `perks` | `farmingHaste` | `1/1.1, 1/1.2, 1/1.35` | 每项 > 0 且 ≤ 16 | 农夫的快手 |
| `perks` | `forestryHaste` | `1/1.1, 1/1.2, 1/1.35` | 每项 > 0 且 ≤ 16 | 林农的快手 |
| `perks` | `fishingHaste` | `0.9, 0.8, 0.7` | 每项 > 0 且 ≤ 16 | 渔夫的快手 |
| `navigation` | `pathSearchBudget` | `8.0` | 1.0–32.0 | 居民寻路节点展开预算的倍率 |
| `living` | `diningMealTicks` | `100` | 20–1200 | 居民在餐桌吃完一份餐食的 tick 数 |

### 联动配置

| 文件 | 段落 | 键 | 默认 | 范围 |
|---|---|---|---|---|
| `folkways_core-create-server.toml` | `labor` | `seatTicks` | `8` | 0–200 |
| `folkways_vanilla-create-server.toml` | `perks` | `conductingHaste` | `0.92, 0.84, 0.76, 0.68` | 每项 > 0 且 ≤ 16 |
| `folkways_vanilla-create-server.toml` | `perks` | `dispatchHaste` | `0.92, 0.85, 0.78, 0.72` | 每项 > 0 且 ≤ 16 |
| `folkways_vanilla-create-server.toml` | `labor` | `dispatchReachTicks` | `10` | 0–1200 |
| `folkways_core-tacz-server.toml` | | `allowedGuns` | 空，表示允许 TaCZ 内置枪械 | |
| `folkways_core-tacz-server.toml` | | `rangeCap` | `24.0` | 1–128 |
| `folkways_core-tacz-server.toml` | | `gunRangeCaps` | `tacz:m1911=16`、`tacz:m870=12` | 每项 `gun_id=格数`，1–128 |
| `folkways_core-chiselsandbits-server.toml` | | `decodeBytes` | `1048576` | 16384–8388608 |
| `folkways_core-chiselsandbits-server.toml` | | `materials` | `256` | 1–4096 |
| `folkways_core-chiselsandbits-server.toml` | | `processingMillis` | `1000` | 10–5000 |
| `folkways_core-chiselsandbits-server.toml` | | `blueprintReads` | `4096` | 1–65536 |
| `folkways_core-chiselsandbits-server.toml` | | `blueprintBytes` | `16777216` | 16384–67108864 |
| `folkways_core-chiselsandbits-server.toml` | | `blueprintMillis` | `500` | 10–5000 |

启动时的可选联动开关位于 `config/folkways_core-integrations.toml`，适用于客户端和服务器（见[模组联动](INTEGRATIONS.zh-CN.md#关闭联动)）。

### 客户端设置

客户端设置位于 `config/`。

`folkways_core-client.toml`：

| 段落 | 键 | 默认 | 作用 |
|---|---|---|---|
| `book` | `itemSearchSyntax` | `JEI` | 选择器的搜索语法：`JEI`、`EMI`、`REI` 或 `AE2`。将鼠标悬停在搜索框上可查看当前语法；切换语法不会改变已保存的物品规则 |
| `book` | `invertWheel` | `false` | 向上滚动改为把滚轮当前持有的东西拉近而不是推远 |
| `book` | `rememberDrawingSettings` | `true` | 只在设置页显示与切换，目前没有任何读取者（见下） |
| `book` | `overlaysWithoutBook` | `false` | 手上没有殖民之书时仍把当前殖民地的区划、路径与工作画在世界上 |
| `book` | `edgeScrollCamera` | `false` | 俯瞰时用屏幕边缘或方向键平移视角，取代 W、A、S、D |
| `street` | `showStreetCrowd` | `true` | 在世界上绘制街景人流剪影 |
| `settings` | `lifePresetHintSeen` | `false` | 设置页那一行生活档提示是否已经显示过 |

`folkways_talk-client.toml` 没有段落，所有键都在根级：

| 键 | 默认 | 范围 | 作用 |
|---|---|---|---|
| `residentTalk` | `true` | | 以气泡显示居民对话 |
| `generateWithAi` | `false` | | 把可见说话者的状态发给为居民对话选定的 jpi-mini 配置 |
| `maxConcurrentRequests` | `3` | 1–8 | 同时进行的 AI 请求数 |
| `dailyRequestCap` | `200` | 0–100000 | 每日 AI 请求上限；0 表示不允许 |
| `fallbackToTemplates` | `true` | | AI 生成没有可用结果时显示模板 |
| `generationWaitSeconds` | `8` | 1–30 | 等待一次生成的最长真实秒数 |

`config/` 里另有三个由游戏写入、不建议手改的文件：

- `folkways-talk-memory.json` —— 每对居民的对话记忆，键为 `SHA-256(世界 + "|" + 较小的 UUID + "|" + 较大的 UUID)`；
  每个键最多 5 次交换，整个文件最多 200 个键。
- `folkways-talk-usage.json` —— 每日 AI 请求计数：`day`（UTC `YYYY-MM-DD`）与 `count`。
- `folkways-assistant.json` —— 助手自身的偏好，现在只剩 `autoApprove`；旧的 `entries` 与 `selectedEntryId` 只在迁移时读取。

`folkways-windows.properties` 保存窗口位置与大小。`folkways-drawing-settings.properties` 在此列出只是照顾旧安装：没有任何代码
读写它，本该喂给它的 `rememberDrawingSettings` 开关只在设置页显示与切换、没有读取者，因此这个文件不会出现，开关也还不改变任何行为。
