# Malice Enderman

面向 **Minecraft 1.20.1 / Forge** 的末影人行为改造模组，最初为整合包 **Seven's malice** 制作。

> 这是一个偏“恶意 / 高压”的末影人玩法模组：会高速传送、拆方块、抢箱子，还会把攻击它的生物抱到高空摔下。

- 仓库：<https://github.com/Woshichinese114514/malice-enderman>
- 当前开发版：`1.2.0-dev1`（原版捍卫者模式，尚未完成游戏内验证，文档待同步）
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
- 搬运流程：记录方块状态与方块实体数据 → 移除原方块 → 随机选择 8～32 格外的水平位置 → 找地表落脚点（要求目标位置及上方 3 格为空气）→ 放置并恢复方块实体 → 末影人传送到目标位置上方。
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

## 安装

1. 安装 Minecraft 1.20.1 与 Forge 47.4.23+。
2. 将 `maliceenderman-1.1.0.jar` 放入客户端与（如使用）服务端的 `mods/` 目录。
3. 启动游戏。生成权重数据包在进入世界时加载，修改后需重进世界或重启游戏。
4. 整合包内可通过 `overrides/mods/` 或 `client-overrides/mods/` 分发（单人生存可只放客户端侧）。

## 构建

需要 JDK 17，并联网下载 Forge / Minecraft 依赖。

```bash
./gradlew build
# 只打包并重混淆 jar：
./gradlew jar
```

产物：`build/libs/maliceenderman-1.2.0-dev1.jar`。

说明：仓库中的 Gradle wrapper 指向腾讯云 Gradle 镜像；如果所在网络访问该镜像不便，可将 `gradle/wrapper/gradle-wrapper.properties` 中的 `distributionUrl` 改为 `https://services.gradle.org/distributions/gradle-8.8-bin.zip`。

## 测试清单

详见 [docs/TESTING.md](docs/TESTING.md)。快速验证：

- [ ] 模组列表显示 **Malice Enderman**，世界正常加载。
- [ ] 注视末影人使其激怒后，出现 2～3 tick 间隔的接近 / 后撤传送，且接近方向变化。
- [ ] 与末影人战斗时，默认每次接近攻击都会掉血；将 `cancelTargetInvulnerability` 设为 `false` 后恢复约每 10 tick 一次。
- [ ] 在低矮空间里确认末影人秒破挡路方块并掉落物品；基岩不可破，黑曜石可破。
- [ ] 攻击末影人，多次后观察 2% 抓取：应在目标上方“剩余血量 ×1.5”格处丢下。
- [ ] 仅注视但不攻击，确认抓取走旧的岩浆 / 高处 / 墙体危险点逻辑。
- [ ] 单箱、熔炉、红石粉等会被搬到 8～32 格外，箱子内容保留。
- [ ] 战斗时 32 格内放苦力怕，确认被抱起送到玩家旁边。
- [ ] 末影人无法进入船 / 矿车。
- [ ] 双箱子会被跳过；宠物、牲畜搬运尚未实现。

## 目录结构

```text
src/main/java/com/seven/malice/enderman/
├── MaliceEndermanMod.java      模组入口与配置注册
├── Config.java                  ForgeConfigSpec 配置定义
├── EndermanEventHandler.java    Forge 事件监听（tick、骑乘、服务器停止）
├── EndermanManager.java         战斗状态机、抓取、苦力怕搬运、危险点逻辑
└── HighValueBlocks.java         高价值方块识别与搬运

src/main/resources/
├── META-INF/mods.toml
├── assets/maliceenderman/lang/  中英文名称
└── data/maliceenderman/forge/biome_modifier/  生成权重数据包

docs/DESIGN.md                   实现细节与状态机说明
```

## 许可

- 模组自身代码：MIT，见 [LICENSE](LICENSE)。
- Forge MDK 脚手架及 Minecraft / Forge 相关部分保留其原许可证，见 [LICENSE-FORGE.txt](LICENSE-FORGE.txt) 与 [CREDITS.txt](CREDITS.txt)。
- Minecraft 是 Mojang Studios 的商标；本项目与 Mojang / Microsoft 无关联。
