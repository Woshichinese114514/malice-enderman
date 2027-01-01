# 设计说明

## 总体架构

- 模组仅包含服务端逻辑，没有自定义方块、物品或实体。
- 两个 Forge 事件入口：
  - `LivingEvent.LivingTickEvent`：服务端每 tick 驱动每只末影人状态机；
  - `EntityMountEvent`：取消末影人登上船 / 矿车的操作。
- 生成权重通过 Forge 数据驱动 biome modifier JSON 实现，不写 Mixin。
- 每只末影人的战斗状态保存在内存 `Map<UUID, State>`，同时在实体持久化 NBT 中记录一个战斗标记，用于在世界重载时清理或恢复状态。
- 配置使用 `ForgeConfigSpec`，文件为 `config/maliceenderman-common.toml`。

## 目标判定

```text
每 tick：
  读取 enderman.getTarget()
    若为空且不在仇恨锁定期：
      尝试 enderman.getLastHurtByMob()
      仅当该攻击者在 100 tick 内造成过伤害且是合法目标时重新设为目标
  若目标非法（死亡 / 不同维度 / 创造或旁观玩家 / 排除类型）→ 退出战斗
  否则若未在自定战斗状态 → 创建状态并设置 NoAI
```

排除类型：`EnderMan`、`EnderDragon`、`WitherBoss`、`Warden`、创造 / 旁观玩家。

## 战斗状态机

状态字段：

| 字段 | 作用 |
| --- | --- |
| `phase` | `APPROACH` 或 `RETREAT` |
| `timer` | 距离下一次传送的 tick 数 |
| `lastDir` | 上一次接近使用的方向索引（0～7） |
| `pendingDir` | 正在打通 / 传送的方向，下一 tick 继续使用 |
| `triedMask` | 本轮已尝试过的方向位掩码 |
| `dirSeed` | 本轮方向选择的随机起点 |
| `carriedCreeper` | 当前作为乘客携带的苦力怕 UUID |
| `originalNoAi` | 进入战斗前的 NoAI 状态，退出时恢复 |

流程：

1. **进入战斗**：设置 `NoAI`，避免原版近战 / 行走目标与自定义循环叠加；开始 `APPROACH`，`timer=0`。
2. **APPROACH**：
   - 选择方向（跳过上一轮方向，直到 8 个方向都尝试过）；
   - `prepareSpot` 清出 1×3 站立空间，再沿视线破坏挡路方块；
   - 可站立时传送过去；攻击前若开启 `cancelTargetInvulnerability`，将目标的 `invulnerableTime` 置 0，再调用 `doHurtTarget`，使每次接近都能造成伤害；关闭该配置时完全遵守原版无敌帧；
   - 进入 `RETREAT`，`timer = random[teleportMinTicks, teleportMaxTicks]`。
3. **RETREAT**：在目标周围 4～8 格寻找安全点传送，然后切回 `APPROACH`，下一次接近会换方向。
4. **结束**：目标失效、玩家切创造 / 旁观、目标死亡或切换维度时退出，`NoAI` 恢复。

### 破坏判定

- 候选点根据目标方块坐标与 8 个偏移计算：四个正方向距离 2 格，四个斜方向约 1.41 格。
- 候选空间 AABB：宽 0.6、高 2.9，脚部高度取目标当前 Y。
- 遍历 AABB 覆盖的方块：
  - 有流体的方块或单元 AABB 与空间相交 → 该方向放弃；
  - 碰撞形状与 AABB 相交且硬度 < 0 → 该方向放弃；
  - 其余相交方块加入待破坏列表，每 tick 最多破坏配置数量，`destroyBlock(..., true, enderman)` 正常掉落。
- 空间清空后，以末影人眼睛高度（脚部 + 2.55）到目标眼睛做 `ClipContext` 射线检测，遇到方块就破坏，直到视线通畅、预算用尽（返回 WAIT）或遇到硬度 < 0 方块（返回 FAIL）。

### 抓取判定

由攻击流程中的 `random < grabChance` 触发，根据 `enderman.getLastHurtByMob() == target` 区分：

- **最近攻击者**：`liftAndDrop`
  - 从目标当前方块位置开始，按半径 0～8 的环形顺序找第一个“地表下方 4 格内无流体”的柱子；
  - 使用 `Heightmap.Types.MOTION_BLOCKING` 取得地表上方第一个空气 Y；
  - 释放 Y = 地表 Y + 目标当前血量 × 1.5，限制在建筑高度上限 - 2 以内；
  - 传送后清零速度和摔落距离，让目标自由落体。
- **非攻击者**（仅由注视等方式激怒）：`tryGrabToHazard`
  - 半径 16 内最近的上方有空气的岩浆 → 原地 x/z 地表 + 24 格 → 半径 8 内最近的、无方块实体且能造成窒息的实心方块内部；
  - 若都找不到，抓取失败。

抓取成功后：

- 清除目标；
- 将 `MaliceEndermanAggroLock` 设置为当前时间 + 40 tick，用于压制“从 lastHurtByMob 重新锁定”；
- 释放可能的苦力怕乘客，恢复 NoAI。

### 高价值方块

- 仅在空闲（无目标）、非载具、非 NoAI 时执行。
- 扫描节奏：每 `highValueScanIntervalTicks` 检查一次；玩家距末影人不超过 32 格；方块距离玩家不超过 `highValueRadius`，垂直范围 ±8。
- 目标方块必须属于单箱 / 陷阱箱 / 木桶 / 潜影盒 / 漏斗 / 发射器 / 投掷器 / 熔炉类 / 工作台 / 红石列表 / 铁砧 / 附魔台，且硬度在 `[0, 50)` 内；双箱子直接跳过。
- 搬运：
  1. 复制 BlockState，若 `hasBlockEntity()` 则用 `saveWithFullMetadata()` 保存 NBT；
  2. 随机方向、8～`highValueTeleportDistance` 格水平距离找落点；
  3. 要求落点可替换、下方方块上表面结实、落点上方 3 格均为空气；
  4. 原位置设为空气，目标位置放置方块，以 `BlockEntity.loadStatic(pos, state, nbt)` 恢复 NBT 并更新坐标字段；
  5. 末影人传送到目标位置上方，冷却 `highValueCooldownTicks`。
- 当前不设置末影人手持方块外观。

### 苦力怕优先

- 条件：当前目标为玩家；末影人 32 格（球面距离）内存在未骑乘、非 NoAI、非当前目标且 `MaliceEndermanDeliveredUntil <= 当前时间` 的苦力怕。
- `Creeper.startRiding(enderman, true)` 作为乘客；记录 UUID 到状态。
- 携带期间：`setNoAi(true)`、`setTarget(null)`、`setSwellDir(-1)`，防止在末影人身上引爆。
- 送达：复用接近 spot 逻辑传送到玩家附近；`stopRiding`、同步位置、恢复 AI、把玩家设为目标、写入 100 tick 冷却；末影人立刻后撤并继续战斗循环。
- 若世界重载后仍有苦力怕乘客，状态会从乘客列表重新同步。

### 载具限制

- `EntityMountEvent`（仅上台方向）取消：末影人 +（`Boat` 或 `AbstractMinecart` 及其子类）。
- 每 tick 兜底：如果末影人的 `getVehicle()` 是以上两类，立即 `stopRiding()`。

## 持久化键

实体 ForgeData 中使用以下键（全部带 `MaliceEnderman` 前缀，避免与其它模组冲突）：

| 键 | 类型 | 用途 |
| --- | --- | --- |
| `MaliceEndermanCombat` | boolean | 世界保存时是否在自定义战斗中，重载时用于清理 / 恢复 |
| `MaliceEndermanAggroLock` | long | 抓取后的仇恨再锁定截止时间（游戏 tick） |
| `MaliceEndermanNextTheftScan` | long | 下一次高价值方块扫描时间 |
| `MaliceEndermanTheftCooldown` | long | 高价值方块搬运冷却截止时间 |
| `MaliceEndermanDeliveredUntil` | long | 该苦力怕被搬运后的冷却截止时间（记录在苦力怕身上） |

## 已知风险

- 战斗时临时 `NoAI` 会阻断末影人原版 AI 以及其它模组挂载在 AI 上的行为；属性、受伤事件、目标读取仍可用。
- 高价值方块扫描是简单的立方体遍历（33×17×33），在大量空闲末影人同时靠近玩家时可能产生性能压力，可通过提高扫描间隔或减少高价值方块范围缓解。
- 双箱子、宠物、牲畜搬运尚未实现。
- 高空摔落对飞行生物、带缓降 / 水桶 / 鞘翅的目标不一定致命；这是原版规则决定的结果。
- 清除目标无敌帧会同时清掉该实体当时剩余的无敌时间，因此附近其它来源的伤害也可能在原本的无敌窗口内生效；关闭 `cancelTargetInvulnerability` 可避免这一点。
