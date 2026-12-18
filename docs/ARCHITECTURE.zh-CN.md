# 架构

[English](ARCHITECTURE.md) · 简体中文

本页概述 Folkways 的核心机制：每个机制回答什么问题、归哪个包、和别的机制怎么衔接。细节以代码和 Javadoc 为准。
玩家可见的行为见 [README](README.zh-CN.md)，升级承诺见[存档兼容性](CONTRIBUTING.zh-CN.md#存档兼容性)。

**世界是唯一的事实来源。** 每个机制都尽量每次从世界读状态，只存世界里读不出来的东西：玩家的意图（谁拥有什么、
设施怎么定义、区划怎么规划）和派生的缓存。派生物（贡献、节点、路网点）一律不进存档，启动时由来源重新发布。

## 三层基础

| 层 | 基本单位 | 一句话 | 包 |
|---|---|---|---|
| 编排 | `Node`（节点） | 居民工作的最小一步 | `core/work`、`core/plan` |
| 交互 | `Control`（控件）= `Signal` \| `Port` \| `Motion` | 和世界交互的最小单位 | `core/facility/api/control` |
| 玩法 | `Facility`（设施：方块 / 路线 / 区域） | 玩法的基本单位 | `core/facility`、`core/front` |

上层用下层：设施通过控件读写世界，通过提交节点让居民干活。

### 节点

```java
interface Node { NodeSpec spec(); … }   // 在哪里做、谁能做、需要什么、产出什么、工作量多少

colony.submit(owner, dimension, work, ended);
colony.withdraw(owner, node);
```

- 节点是暂态的，不进存档。**谁提交，谁负责**：重启后由提交域（区域的 presence、施工、损管……）重新提交。
  可选的设施 UUID 标记工作属于哪个设施。
- 计划器（`core/plan`）把居民的需求、工作坊和节点组合成每个居民的工作计划；节点只声明自己的条件，
  不知道是谁、按什么顺序来做。
- `NodeKinds` 注册可由脚本经状态树路径 `nodes/<名>` 直接创建的节点类型。

### 控件

```java
sealed interface Control permits Signal, Port, Motion { WorldPos anchor(); String part(); }

interface Signal extends Control { … }   // 拉杆、按钮、红石输入：写值、脉冲、反馈
interface Port<R> extends Control { … }  // 箱子、流体槽、AE2/RS2 网络：存入、取出
interface Motion extends Control { … }   // 可驱动的运动部件
```

控件没有含义，也不跨 tick 保存：每次都由适配器注册表（`Controls`、`Ports`）从世界里的方块、能力和实体重新解析，
同一个位置由优先级高的适配器决定。原版方块的适配器在 `core/shell/neoforge`，集成的在各自的 `core/shell/<集成>`。
控件只是候选，被某个设施按名字引用后才有意义。

### 设施

```java
interface Facility {
    Map<String, Reading> readings(level);
    Optional<Component> invalidReason(level);          // 当前为什么不能工作
    List<Contribution> projections(level, readings);   // 对别的系统的影响
    Card card();                                       // 提供哪些操作
    …
}
```

设施不一定是方块，农田区域和施工工地都是设施。显示位置、卡片和信息都由设施自己声明，各种来源都通过 `Operating`
提供卡片，所以卡片在哪种设施上都一样用。`Facilities.at` 找出覆盖某个位置的可见设施，点选方块打开卡片就靠它。

新玩法就是一种设施：通过控件读写世界，通过提交节点让居民干活，通过贡献影响别的系统。

- **状态以世界为准。** 设施只看自己涉及的方块和读数。它们缺失或不对时，设施给出 `invalidReason`，不提交节点、
  不产出贡献，但仍然登记着，原因消失后自动恢复。规程失败后重新提交，按新的读数重新规划。
  绘制的设施只有在卡片上删除，或由助手、脚本显式删除时才会消失。
- **操作人员。** 除了职业条件，设施的工作还须通过两个独立的 UUID 白名单：设施到居民、居民到设施；空名单表示不限。
- **形状与来源。** 玩家把设施画成方块、点、路线或区域（`Claimed`）；种类由 `Delegation` 声明，玩法由 `HoldingKind` 提供。
  设施还来自玩家或助手的定义（`DefinedFacilities`）、直接从方块认出的工作站（`Prefabs`），以及矿车、列车、
  施工订单等实体或服务（`RuntimeFacilities`）。
- **物流路线与控件写入。** 物流路线只由设施声明，不从方块摆放识别；写入控件只在规程运行中发生。
- **脚本。** 玩家定义的设施，玩法决策写在它的 Starlark 脚本里。Starlark 跑得太慢的运算放进 Java 内置函数，
  脚本需要的世界数据以主线程取得的读数传入。

**贡献。** `Facilities` 按 `Contribution` 的类型分发到各自的通道：

```java
sealed interface Contribution {
    record Hop(…)        // → 寻路的跳跃边；Keepout、Closure、Obstacle 也影响寻路
    record Protection(…) // 禁止居民破坏这些方块
    record Lane(…)       // → 由机械完成的搬运边
    record Workshop(…)   // → 计划器可用的工作坊
    record Field(…)      // → 环境场的源
    …
}
```

每个通道都是一个 `core/base/Published<T>`：来源每次发布都整组替换，发布空列表就是撤回。里面的东西都不进存档，
所以贡献每次重建而不是恢复。脚本写在 `fields/<名>`、`nodes/<名>` 下的条目是所属设施的声明，走同样的通道。

### 殖民地的玩法作用域

玩法模块通过 `Declaring.colony` 声明每个殖民地的作用域，可以只在有东西用到它时启用（`ColonyContext.activeWhileHeld`、
`activeWhileKept`、`activeWhileStores`、`activeWhileLicensed`）。休眠的作用域保留可读取的共享服务，但不做工作；
停用时撤回它的工作和发布的内容。

## 建在三层之上的系统

### 寻路与路网

`core/travel` 为每个殖民地维护一张路网（`WayGraph`）：`Waypoints` 在居民走过的地方撒点并连边，`Roaming` 负责探索和裁剪。
设施的贡献加入跳跃边、改变边能不能走。边按真实步行速度计时，在 `folkways_core:fast_walk` 标签的方块上更快，
所以居民偏爱走铺过的路；方块变化会撤销受影响的边。

### 施工与图纸

`core/build` 把图纸变成世界里的方块。图纸包括蓝图（截取或上传的结构）和 pattern：用 Starlark 写的 CGA 风格形状文法，
由 `core/build/draft` 解释并贴合地形；内置风格在 Vanilla 的 `folkways/pattern/` 下。`BuildOrders` 和 `BuildSite`
把图纸拆成节点交给建筑工，创造模式下 `CreativePrinting` 直接放方块。损管（`MaintenanceOrders`）按记录的基线修复，
建成的施工默认会得到一个损管区域。`Buildings` 为每次建成的施工留一条轻量记录，供图纸的 `on_built` 脚本使用，
脚本的改动可以撤销和重跑。

### 区划

`core/build/district` 让玩家涂抹方块的面并指定种类（居民区、农场、林场、道路、城墙……），所以区划可以覆盖洞底、崖壁和天花板。
种类的 Starlark `layout` 把涂抹范围分成地块和街道，`DistrictGrowth` 为它们下建造单，街道从居民已经能走到的地方向外排；
整片田地的种类则维护一个区域设施。建造单要等路网能从殖民地已持有的位置走到它，才真正动工。
种类定义在数据包 `folkways/district/` 下（见[数据包](DATAPACKS.zh-CN.md)）。

### 空间与环境场

`core/world/api` 的 `HousingRooms` 从床、工作站等锚点泛洪，找出封闭的房间，用途由 `RoomUses` 根据数据定义匹配；
绘制范围和未完成的开挖区也算作空间。`Fields` 从世界采样安全与舒适两个环境场。等级和场只做缓存，不保存。

### 方块变化

`BlockWatch` 让系统按自己读取的方块或区域和关心的方块类型订阅，收到匹配的写入后增量更新，而不必重新扫描。
不是方块写入的变化仍由定时刷新处理。

### 居民效果与心情

居民数值统一由 `Effects` 改变，这是一份每项修饰值都注明来源的账本。心情、评价和人际关系都从当前处境和记住的经历推导；
只保存经历、亲属关系和两个天生特质的 ID。Talk 只呈现这些结果，素材来自各领域记录在 Core 内存日志 `ColonyTopics` 里的近期事件。

### 状态树与脚本

`core/state` 把殖民地暴露成一棵可读写的状态树（`StateRegistry`）：

```
facilities/<名>   blocks/…   buildings/<id>   districts/<id>
nodes/<名>        fields/<名>   residents/…   …
```

写入先进 `StateDraft` 预览，确认后执行；可写范围由 `Scope` 限制。助手的工具、建筑的 `on_built` 脚本和
Starlark 运行时（`core/script`）都走这棵树。

## 公开 API 与数据约定

其他模组和数据包通过稳定 ID 与一小组公开类型使用 Core 和 Vanilla。细节以 Javadoc 为准，下面只是约定概览。

**稳定 ID 与版本化编解码**

- 地块角色是登记在 `ParcelRoles` 里的稳定 ID（`folkways_core:default`、`crop_plot`、`fallow`、`plant_nursery`、`pen`、`grazing`、`shelter`、`forest_stand`、`forest_nursery`、`mine_face`、`bench`、`dock`、`water`）。`ParcelRoles.register(ParcelRole)` 可追加角色；`ParcelRole` 自带 `Schema` 与 `ParcelSettingsCodec`（标准编解码器按设置名保存设施值）。区域隐式地块保留 ID `default`；`ZoneParts.of(...)` 同时解析显式地块与默认地块，不改动旧的单区域存档（至多 64 个地块、互不重叠、所有格都在区域内）。
- `CropPlan`（格式 1）不可变：`SINGLE`、`MIX_STRIPES`、`MIX_CHECKER`、`FALLOW`、`ROTATION` 或 `NURSERY`，1–4 种不重复作物，轮作组 0–63，周期 1–3650；`CropPlan.save()` 与 `load(CompoundTag)` 都会检查格式。
- `DietProfile` 是 `folkways/feed` 的可重载记录（`animal` 或 `fallback`、1–16 个饲料选择器、正的 `daily_demand`）。`TreeSpecies` 可从标签、命名约定、`TreeSpecies.registerResolver(...)` 或 `TreeSpecies.register(...)` 解析。`StandPlan`（格式 1）保存采伐强度 0–100、保留率 0–1、目标与保留树种、采伐与更新方式、补植树种/密度与模式；这些类型都不保存林龄、成熟度、生长时间或胸径。
- 数据文件声明 `schema_version`（当前为 1），并拒绝未知字段或不支持的版本。产出与加工重载保留 `diagnostics()`，工具与 `/folkways debug diagnostics` 无需翻服务端日志即可报告跳过文件与无法读取的 ID。

```java
ParcelRoles.register(ParcelRole.plain(ResourceLocation.fromNamespaceAndPath("example", "orchard")));
ZoneParts parts = ZoneParts.of(zoneId, delegation, zoneCells, defaultSettings, ParcelRoles.CROP_PLOT, parcels);
CropPlan plan = CropPlan.mixStripes(List.of(ResourceLocation.withDefaultNamespace("wheat"),
    ResourceLocation.withDefaultNamespace("carrot")));
TreeSpecies.register(ResourceLocation.fromNamespaceAndPath("example", "peach"),
    ResourceLocation.fromNamespaceAndPath("example", "peach_log"),
    ResourceLocation.fromNamespaceAndPath("example", "peach_sapling"),
    ResourceLocation.fromNamespaceAndPath("example", "peach_leaves"));
```

**设施效果、产出与品质**

- `EffectScope` 是密封类型：全设施、地块（角色/ID）、格（predicate/covered/understory）、实体（角色/ID）或工作 ID。全设施查询绝不包含更窄作用域；档案 JSON 使用相同名称。
- `FacilityOutput.settle(source, context, modifiers, random)` 结算一个主产出周期（`schema_version` 为 1 的 `OutputProfile`），`FacilityOutput.settleProduced(...)` 为已产出的物品堆附加品质，`FacilityOutput.deliver(container, batch)` 返回送达数量与剩余。调用交付之前不会改动世界。
- `QualityId` 提供数据组件用的 `CODEC` 与 `STREAM_CODEC`；`QualityApi` 用 `id`/`get`/`is` 读取、`set` 写入、`clear` 清除，并允许第三方加工者用 `declareOutput(stack, id)` 声明自己的产出（每个交付出的物品堆至多一次）。`QualityRoll` 掷出精品资格与概率，`QualityFeedRule` 在栏舍当天用掉的每一份都是精品饲料时让其动物主产出必为精品，`QualityPropagation` 根据实际消耗的原料决定配方到产出的品质传递。

```java
OutputBatch batch = FacilityOutput.settle(source, context, modifiers, level.getRandom()).orElseThrow();
QualityRoll roll = QualityRoll.forFacility(context, level, premiumModifiers);
OutputBatch settled = batch.roll(roll, level.getRandom());
FacilityOutput.Delivery delivery = FacilityOutput.deliver(container, settled);
```

**工作、加工，以及社会、记忆与道路接口**

- `MachineWork` 命名外部机械可以做的工作（`folkways_core:till`、`plant`、`harvest`、`fell`、`mine`、`haul` 及自定义 ID）；`MachineRules` 读取提供器规则，自己绝不产出物品。
- `ProcessingWork`（可重载，`schema_version` 1）描述一座设施的一个加工节点：站点/燃料标签、`stations_min`、`fuel_blocks_min`、`stores_min`、`premium_chance_add`、`classify_outputs` 与 1–128 个配方；产出只有一份主产出，绝不产生副产物。
- `core.front.api.read.Residents` 安装快照来源（`Residents.Source`）提供 `Snapshot`、`Relationship` 与 `SocialMemory` 记录，`Residents.listen(Chat)` 送出闲聊时刻；`ColonyTopics` 记录并挑选近期具体的殖民地事件供服务端 Talk 使用，只保存在内存中。
- `core.travel.api` 通过 `Passages.register`/`publish`/`published`、`TravelSources`（殖民地 ID、居民体、跳跃边）与 `TrafficFeedback`（走过与走错的边）暴露道路数据。

## 持久化

Core 的 `base.persist.upgrade` 在任何读取方看到之前先升级原始 NBT。每个持有世界数据的模组从自己的 `upgrade` 包注册迁移步骤：

```java
interface Step {                 // 例如 core/upgrade/V5_Facilities
    int target();                // 升级到的 DataVersion
    Surface surface();           // COLONY_REGISTRY | CROP_CARE | ENTITY | BLOCK_ENTITY
    void apply(CompoundTag raw); // 原始 NBT，字面量键
}
```

改名的注册 ID 用 NeoForge 别名解析，物品组件由各自的编解码器规范化。没有版本戳的数据按当前格式处理，因此命令和模板不会被误迁移。

## 模块分工

- **Core 提供引擎**：以上所有机制，不包含具体玩法内容，另有 `core.shell.<mod>` 下的全部第三方适配。
  适配只回答「怎么做」（端口、控件、武器怎么开火），不登记职业、区域和工作。
- **Vanilla 包含居民玩法**：职业、工作、持有物种类、预制设施、内置样式和区划种类，以及各集成的玩法部分（`vanilla.<mod>`），
  只在目标模组加载时启用。
- 被适配的对象在哪一层，适配就放在哪一层。Core 不能依赖 Vanilla，所以针对人类居民的适配留在 Vanilla；傀儡没有需求，放在 Core。
  AE2 和 RS2 是例外，整体放在 Core。
- **扩展**（Airline、Assistant、Talk）在 Core 的 API 上实现各自的玩法。只有独立玩法才单独成模组。
  集成都是可选依赖；Core 启动时检查版本，不支持时关闭该集成。
