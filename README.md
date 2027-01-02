# Malice Enderman

面向 **Minecraft 1.20.1 / Forge** 的末影人行为改造模组，最初为整合包 **Seven's malice** 制作。

> 这是一个偏“恶意 / 高压”的末影人玩法模组：会高速传送、拆方块、抢箱子，还会把攻击它的生物抱到高空摔下。

- 仓库：<https://github.com/Woshichinese114514/malice-enderman>
- 当前候选版：`1.2.0-rc2`（原版捍卫者模式 + 搬运高价值方块后留在原位置的嘲讽告示牌；已在 Forge 1.20.1-47.4.23 开发服务器完成 Mixin 开/关运行时烟测、服务器侧自动化验证与告示牌验证；玩家测试清单见 [docs/RC2-PLAYER-TESTING.md](docs/RC2-PLAYER-TESTING.md)，完整验证项见 [docs/TESTING.md](docs/TESTING.md)）
- 稳定版下载：<https://github.com/Woshichinese114514/malice-enderman/releases/tag/v1.1.0>（`maliceenderman-1.1.0.jar`）

## 环境

| 项目 | 版本 |
| --- | --- |
| Minecraft | 1.20.1 |
| Forge | 47.4.23+（1.20.1 分支） |
| Java | 17 |
| 运行侧 | 客户端与服务端都需要（不是 client-only 模组） |

## 功能

### 生成权重

- 主世界与下界：给末影人额外增加权重 30 的生成条目。原版权重为 10，因此总权重变为 40，相对概率约为原来的 4 倍。
- 末地：不添加修改器，保持原版。
- 数据文件：`data/maliceenderman/forge/biome_modifier/enderman_x4_overworld.json`、`enderman_x4_nether.json`。
- 注意：修改器按 `#minecraft:is_overworld` 和 `#minecraft:is_nether` 群系标签生效，所以原本不生成末影人的群系（例如蘑菇岛）也会获得该条目；整合包新增的主世界 / 下界群系同样生效。

### 战斗循环

- 末影人一旦拥有有效目标（玩家注视、任何生物攻击或激怒它），就进入自定义战斗状态。
- 空闲传送频率保持原版不变。
- 进入战斗后会临时设置 `NoAI` 接管行动，每 **2～3 tick** 传送一次（可配置）：
  1. 传送到目标身边并攻击一次；
  2. 2～3 tick 后向 4～8 格外的安全位置后撤；
  3. 再过 2～3 tick 换一个方向传送到目标身边，重复。
- 每次接近会尝试 `doHurtTarget`；默认配置会先清空目标的无敌帧（`cancelTargetInvulnerability`），因此每次接近都能造成伤害；设为 `false` 时遵守原版 10 tick 无敌帧，实际掉血约每 10 tick 一次。
- 接近方向从目标周围 8 个候选位置中选取，尽量避开上一次使用的方向；候选点依次尝试，直到找到可站立 / 可打通的位置。
- 排除目标：Boss、凋灵、末影龙、监守者、末影人自己；创造 / 旁观玩家不参与。
- 目标死亡、消失、切维度或变为创造模式时退出战斗并恢复 AI。

### 原版捍卫者模式

- 候选：同世界存活的非 `minecraft:` 命名空间 `LivingEntity`；玩家、所有 `EnderMan` 子类、非生物不算。模组 Boss 与被动生物都算候选，敌对优先。
- 敌对判定：`Enemy`、`MONSTER` 分类，或当前拥有 `target`。
- 进入条件：末影人空闲、无普通目标、不是乘客、不在捍卫冷却中；每 `defenderScanIntervalTicks`（默认 10）扫描一次，在 `defenderDetectionRadius`（默认 64 格）内找候选，有敌对候选时优先选最近的敌对候选。
- 捍卫中：完全不把玩家设为目标、不还手、不因被玩家攻击而退出；目标跑出 64 格仍继续追，直到目标死亡、消失或切换维度。目标失效后只在 64 格内找下一个，一个都没有就退出。当前目标不是敌对时，周期扫描出现敌对候选会切到敌对候选。
- 退出：清除目标和 `lastHurtByMob`，恢复进入前的 `NoAI`，并立刻进入 `defenderCooldownTicks`（默认 100 tick）冷却；冷却期间不进入捍卫，普通战斗和空闲搬运照常。
- 战斗循环复用普通战斗逻辑：每 tick 最多传送一次，逼近攻击与 `defenderRetreatMin`～`defenderRetreatMax`（默认 8～16 格）后撤交替，约每 2 tick 攻击一次；传送音效 / 粒子按 `defenderTeleportFxIntervalTicks`（默认 4 tick）限频。捍卫中关闭高价值方块搬运与苦力怕投送，保留逼近拆路，以及对当前目标仍适用的 2% 抓取（`grabChance`）。
- 减伤：按剩余血量从满血时的 0 到 `defenderReductionHealthFraction`（默认 10%）时的 `defenderMaxDamageReduction`（默认 0.995）线性变化；低于 10% 也保持 0.995。事件伤害先按此减伤，再限制单次不超过最大血量的 `defenderDamageCapFraction`（默认 10%）。
- 直接改血：不经过伤害事件的 `setHealth` 只受每 tick 最大血量 10% 的守卫约束（`getHealth` 兜底）；开启 `defenderStrictSetHealth`（默认关闭）后，可选 Mixin 会在 `setHealth` 调用瞬间把单次下调钳制到最大血量的 10%，守卫仍会按 tick 再核对一次。
- 自保：捍卫中免疫溺水、岩浆、冰冻、摔落伤害；每 tick 清除击退、全部药水效果、火焰与冰冻 tick；`/kill` 的 `generic_kill` 与虚空伤害（`fell_out_of_world` / `out_of_world`）不设防。
- 25% 真伤：普通攻击命中且目标仍存活时，再按末影人当前 `ATTACK_DAMAGE` 的 25% 直接 `setHealth`，无视护甲、抗性、吸收与无敌帧；击杀走正常死亡与掉落。
- 当前目标侧（只针对当前捍卫目标）：禁止回血、禁止新增益效果、取消 `EntityTeleportEvent`、取消 `LivingChangeTargetEvent`（禁止切换或清空目标）。仅拦 Forge 事件，不修改目标侧类。
- 亡语：捍卫者被认定为真实死亡时触发一次。对其死亡位置 `defenderDeathRadius`（默认 64 格）内所有候选先造成无源 `fell_out_of_world` 虚空伤害（`defenderDeathVoidDamage`，默认 1,000,000），仍存活则 `setHealth(0)`，仍未死则调用 `die(fell_out_of_world)`。玩家、原版生物、末影人不受影响；直接用命令 `discard` / `remove` 不拦。
- 可选 Mixin：`LivingEntitySetHealthMixin` 始终随 jar 加载，但只有 `defenderStrictSetHealth=true` 时才产生钳制行为；默认关闭时不影响原版 / 其它模组的 `setHealth`。

### 最小路径破坏

- 末影人会在目标周围寻找 1×3 的站立空间（碰撞箱 0.6×2.9）：
  - 先破坏该空间内的碰撞方块并清出落脚位置；
  - 再从候选位置检查到目标的视线，沿视线破坏仍挡路的方块。
- 破坏是瞬时的（`destroyBlock` 并正常掉落），不受挖掘时间限制。
- 每 tick 最多破坏 4 块（可配置）。
- 只排除硬度为负的方块（基岩、屏障、命令方块等）；黑曜石可以破坏。
- 流体方块会阻止该方向；若 8 个方向都失败，等待 5 tick 后重试。

### 抓取与搬运

触发概率为**每次攻击 2%**（可配置），每次触发按目标类型分两种处理：

**A. 目标最近攻击过末影人**（`getLastHurtByMob()` 等于目标）

- 将目标在**原地正上方**（同一根竖直柱子）抬高后丢下。
- 掉落高度 = 目标的**当前剩余血量 × 1.5 格**。血量是末影人打中这一下之后的血量。
- 优先使用目标所在位置；如果该柱子下方是水（会抵消摔落伤害），在半径 8 格内寻找最近的“下方 4 格内无流体”的柱子。
- 若附近找不到无水柱子，则回退到 B 的危险点逻辑。
- 抬高后目标自由落体，自然承受摔落伤害。

**B. 目标只是因为注视等原因被激怒，未实际攻击末影人**

按以下优先级传送到危险点：

1. 半径 16 格内最近的、上方有空气的岩浆上方；
2. 目标头顶地表上方 24 格的高处；
3. 半径 8 格内最近的可窒息实心方块内部（墙体内部）。

若三者都不存在则不触发。

补充：

- 抓取为直接传送，没有可见的“抱着走”动画。
- 抓取成功后末影人会结束当前战斗、清除目标，并设置 40 tick 的仇恨锁定，避免立刻重新从 `lastHurtByMob` 重新锁定。
- 创造 / 旁观玩家不会被抓取。

### 高价值方块搬运

- 末影人在空闲状态下，若 32 格内有玩家，会每 20 tick 扫描该玩家周围 16 格内的高价值方块。
- 搬运成功后冷却 100 tick。
- 会拆走并重新摆放以下方块，**保留方块实体 NBT**（箱内物品、熔炉进度等会一起搬迁）：
  - 容器：箱子（仅单箱）、陷阱箱、木桶、潜影盒、漏斗、发射器、投掷器；
  - 工作方块：熔炉、高炉、烟熏炉、工作台；
  - 红石相关：红石粉、红石火把、墙上的红石火把、中继器、比较器、拉杆、按钮、压力板、侦测器、普通 / 黏性活塞、阳光探测器、标靶；
  - 铁砧（含破损状态）、附魔台。
- 搬运流程：记录方块状态与方块实体数据 → 移除原方块 → 随机选择 8～32 格外的水平位置 → 找地表落脚点（要求目标位置及上方 3 格为空气）→ 放置并恢复方块实体 → 在原位置放置嘲讽告示牌 → 末影人传送到目标位置上方。
- 嘲讽告示牌：搬运成功后，原位置会留下一个橡木告示牌，文字为：
  - 第一行：`杂鱼玩家的东西被偷走啦！～`
  - 第二行：`猜猜在哪里呢`
  - 第三行：`x, y, z`（搬运后方块所在的坐标）
  - 优先放置立式告示牌；原位置下方没有支撑时（例如被搬走的是墙上的红石火把）会尝试在相邻实心墙面上放置墙挂告示牌；仍无法放置则跳过，不影响搬运本身。
- **限制**：双箱子会被跳过，避免拆开一半时产生物品异常；目前没有让末影人手中显示所搬方块的客户端同步。

### 苦力怕优先

- 当末影人正在与玩家战斗，且以末影人为中心 32 格内存在可用苦力怕时，会优先处理苦力怕而不是攻击玩家。
- 选择最近的一只（排除当前目标、已骑乘、被标记为 NoAI、或 100 tick 内已经搬运过的苦力怕）。
- 末影人会成为苦力怕的载具并暂时禁用苦力怕 AI / 清空目标 / 重置膨胀进度。
- 把苦力怕送到玩家身旁的候选站立点后放下，重新启用 AI 并把玩家设为目标，然后立刻后撤。
- 同一只苦力怕有 100 tick 的再搬运冷却。
- 其它怪物不会被主动抱起。

### 不能使用载具

- 通过 `EntityMountEvent` 取消末影人骑乘船或任意矿车的操作。
- 每 tick 检查一次，若末影人已经在船 / 矿车中则强制下车，覆盖命令、推动、加载存档等绕过事件的情况。
- 覆盖原版船、运输船（`Boat` 的子类）以及所有 `AbstractMinecart` 子类。

### TODO

- 主动抱走玩家附近的宠物、牲畜并放到危险位置（原需求中提到的功能，暂未实现）。
- 双箱子整体搬运。

## 配置

配置文件位置：游戏实例下的 `config/maliceenderman-common.toml`（首次启动自动生成）。

| 键 | 默认值 | 说明 |
| --- | --- | --- |
| `grabChance` | `0.02` | 每次攻击触发抓取的概率（0～1） |
| `cancelTargetInvulnerability` | `true` | 每次战斗攻击前清除目标无敌帧；`false` 则遵守原版无敌帧 |
| `teleportMinTicks` | `2` | 战斗传送最小间隔（tick） |
| `teleportMaxTicks` | `3` | 战斗传送最大间隔（tick） |
| `breakBlocksPerTick` | `4` | 每 tick 最多破坏的方块数 |
| `creeperRadius` | `32` | 苦力怕优先搜索半径（格） |
| `highValueRadius` | `16` | 以玩家为中心搜索高价值方块的半径（格） |
| `highValueCooldownTicks` | `100` | 搬走高价值方块后的冷却（tick） |
| `highValueTeleportDistance` | `32` | 高价值方块随机传送的最大水平距离（格） |
| `hazardRadius` | `16` | 危险点逻辑搜索岩浆的半径（格） |
| `highPlaceHeight` | `24` | 危险点逻辑中“高处”相对地表的抬升高度（格） |
| `creeperDeliveryCooldownTicks` | `100` | 同一只苦力怕两次搬运之间的冷却（tick） |
| `highValueScanIntervalTicks` | `20` | 空闲末影人扫描高价值方块的间隔（tick） |
| `defenderDetectionRadius` | `64` | 捍卫候选搜索半径（格） |
| `defenderScanIntervalTicks` | `10` | 空闲 / 寻找下一个目标时扫描候选的间隔（tick） |
| `defenderCooldownTicks` | `100` | 退出捍卫后的再进入冷却（tick） |
| `defenderRetreatMin` | `8` | 捍卫后撤最小距离（格） |
| `defenderRetreatMax` | `16` | 捍卫后撤最大距离（格） |
| `defenderMaxDamageReduction` | `0.995` | 减伤上限（剩余 10% 血量及以下） |
| `defenderReductionHealthFraction` | `0.10` | 达到减伤上限的剩余血量比例 |
| `defenderDamageCapFraction` | `0.10` | 单次事件伤害最多损失的最大血量比例 |
| `defenderDeathRadius` | `64` | 亡语范围（格） |
| `defenderDeathVoidDamage` | `1000000.0` | 亡语无源虚空伤害数值 |
| `defenderStrictSetHealth` | `false` | 是否启用可选 Mixin 的即时 `setHealth` 钳制 |
| `defenderTeleportFxIntervalTicks` | `4` | 传送音效 / 粒子最小间隔（tick） |

## 安装

1. 安装 Minecraft 1.20.1 与 Forge 47.4.23+。
2. 将 `maliceenderman-1.1.0.jar`（稳定版）或候选版 / 自行构建的 `maliceenderman-1.2.0-rc2.jar` 放入客户端与（如使用）服务端的 `mods/` 目录。
3. 启动游戏。生成权重数据包在进入世界时加载，修改后需重进世界或重启游戏。
4. 整合包内可通过 `overrides/mods/` 或 `client-overrides/mods/` 分发（单人生存可只放客户端侧）。

## 构建

需要 JDK 17，并联网下载 Forge / Minecraft 依赖。

```bash
./gradlew build
# 只打包并重混淆 jar：
./gradlew jar
```

产物：`build/libs/maliceenderman-1.2.0-rc2.jar`。

说明：仓库中的 Gradle wrapper 指向腾讯云 Gradle 镜像；如果所在网络访问该镜像不便，可将 `gradle/wrapper/gradle-wrapper.properties` 中的 `distributionUrl` 改为 `https://services.gradle.org/distributions/gradle-8.8-bin.zip`。

## 测试清单

详见 [docs/TESTING.md](docs/TESTING.md)；参与 `1.2.0-rc2` 玩家测试请看 [docs/RC2-PLAYER-TESTING.md](docs/RC2-PLAYER-TESTING.md)。快速验证：

- [ ] 模组列表显示 **Malice Enderman**，世界正常加载。
- [ ] 注视末影人使其激怒后，出现 2～3 tick 间隔的接近 / 后撤传送，且接近方向变化。
- [ ] 与末影人战斗时，默认每次接近攻击都会掉血；将 `cancelTargetInvulnerability` 设为 `false` 后恢复约每 10 tick 一次。
- [ ] 在低矮空间里确认末影人秒破挡路方块并掉落物品；基岩不可破，黑曜石可破。
- [ ] 攻击末影人，多次后观察 2% 抓取：应在目标上方“剩余血量 ×1.5”格处丢下。
- [ ] 仅注视但不攻击，确认抓取走旧的岩浆 / 高处 / 墙体危险点逻辑。
- [ ] 单箱、熔炉、红石粉等会被搬到 8～32 格外，箱子内容保留。
- [ ] 搬运后原位置出现橡木告示牌，三行文字与目的坐标正确。
- [ ] 战斗时 32 格内放苦力怕，确认被抱起送到玩家旁边。
- [ ] 末影人无法进入船 / 矿车。
- [ ] 双箱子会被跳过；宠物、牲畜搬运尚未实现。

捍卫者模式快速验证（完整清单见 TESTING.md）：

- [ ] 只放原版生物不触发捍卫；放置模组敌对 / 被动生物后，空闲末影人进入捍卫并优先敌对。
- [ ] 捍卫中玩家攻击不切目标、不退出，伤害每击被限制在最大血量 10%。
- [ ] 目标跑出 64 格仍被追；目标消失后 64 格内无候选时退出并冷却 100 tick。
- [ ] 后撤 / 减伤数值：满血无减伤，10% 血量及以下减伤 99.5%。
- [ ] `/kill` 与虚空伤害可杀死捍卫者并触发亡语；`defenderStrictSetHealth=true` 可即时钳制直接 `setHealth`。

## 目录结构

```text
src/main/java/com/seven/malice/enderman/
├── MaliceEndermanMod.java      模组入口与配置注册
├── Config.java                  ForgeConfigSpec 配置定义
├── EndermanEventHandler.java    Forge 事件监听（tick、骑乘、服务器停止）
├── EndermanManager.java         战斗状态机、抓取、苦力怕搬运、危险点逻辑
├── DefenderManager.java         捍卫者候选 / 状态 / 减伤 / 亡语 / 真伤
├── DefenderEventHandler.java    捍卫者事件拦截（伤害、死亡、回血、效果、传送、切换目标等）
├── HighValueBlocks.java         高价值方块识别与搬运
└── mixin/LivingEntitySetHealthMixin.java  可选 setHealth 钳制（默认关闭）

src/main/resources/
├── META-INF/mods.toml
├── maliceenderman.mixins.json  Mixin 配置（注入类始终加载）
├── assets/maliceenderman/lang/  中英文名称
└── data/maliceenderman/forge/biome_modifier/  生成权重数据包

docs/DESIGN.md                   实现细节与状态机说明
```

## 许可

- 模组自身代码：MIT，见 [LICENSE](LICENSE)。
- Forge MDK 脚手架及 Minecraft / Forge 相关部分保留其原许可证，见 [LICENSE-FORGE.txt](LICENSE-FORGE.txt) 与 [CREDITS.txt](CREDITS.txt)。
- Minecraft 是 Mojang Studios 的商标；本项目与 Mojang / Microsoft 无关联。
