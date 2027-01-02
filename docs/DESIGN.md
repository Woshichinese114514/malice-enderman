# 设计说明

## 总体架构

- 模组仅包含服务端逻辑，没有自定义方块、物品或实体；唯一的 Mixin 只转换原版 `LivingEntity.setHealth`，且在客户端 / 非捍卫者上无行为。
- Forge 事件入口：
  - `EndermanEventHandler`：`LivingEvent.LivingTickEvent`（每 tick 驱动末影人状态机）、`EntityMountEvent`（取消末影人上船 / 矿车）、`ServerStoppedEvent`（清空内存状态）；
  - `DefenderEventHandler`：捍卫者伤害、死亡、摔落、击退、呼吸、回血、药水效果、传送与切换目标事件（见下文事件表）。
- 生成权重通过 Forge 数据驱动 biome modifier JSON 实现，不写 Mixin；Mixin 仅用于可选的 `defenderStrictSetHealth`（`LivingEntitySetHealthMixin`，配置位于 `maliceenderman.mixins.json`，类始终随 jar 加载）。
- 末影人状态保存在内存 `EndermanManager.STATES` 与 `DefenderManager.STATES`，同时在实体持久化 NBT 中记录战斗 / 捍卫标记，用于世界重载时清理或恢复。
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
  5. 原位置调用 `placeTheftSign` 放置嘲讽告示牌（见下）；
  6. 末影人传送到目标位置上方，冷却 `highValueCooldownTicks`。
- 嘲讽告示牌（1.2.0-rc2 新增）：
  - 先尝试立式橡木告示牌（`Blocks.OAK_SIGN`，随机 `StandingSignBlock.ROTATION`），要求 `canSurvive`（下方有结实支撑）；
  - 否则按水平方向尝试墙挂橡木告示牌（`Blocks.OAK_WALL_SIGN`，要求相邻实心墙面支撑）；仍失败则跳过，不影响搬运结果；
  - 正面三行分别为 `杂鱼玩家的东西被偷走啦！～`、`猜猜在哪里呢`、`<目的地 x, y, z>`，第四行为空；写入 `SignBlockEntity` 正面 `SignText` 后 `sendBlockUpdated` 同步；
  - 目标位置放置失败并回滚原方块时不放置告示牌；告示牌是普通橡木告示牌，玩家可以破坏或编辑。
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

## 原版捍卫者模式

### 候选与敌对判定

- 候选：与末影人同世界、存活且未移除、不是 `Player`、不是 `EnderMan` 子类，并且 `BuiltInRegistries.ENTITY_TYPE` 的命名空间不是 `minecraft` 的 `LivingEntity`。模组 Boss 与被动生物都算候选。
- 敌对：`instanceof Enemy`、`MobCategory.MONSTER`，或 `Mob#getTarget() != null`。
- 扫描用 `level.getEntitiesOfClass(LivingEntity.class, owner.getBoundingBox().inflate(radius), ...)` 并通过 `distanceToSqr(owner) <= radius²` 做球面过滤；有敌对候选时返回最近的敌对候选，否则返回最近的任意候选。

### 进入、退出与冷却

- `DefenderManager.tryEnter` 只在 `EndermanManager.tick` 的空闲分支（`getTarget() == null && !isPassenger()`）被调用。条件：存活、未移除、不是乘客、没有普通目标、当前不在捍卫、`gameTime >= MaliceEndermanDefenderCooldown`、`gameTime >= MaliceEndermanDefenderNextScan`。每次实际扫描都把 `MaliceEndermanDefenderNextScan` 推进 `defenderScanIntervalTicks`。
- 进入时记录 `originalNoAi`、`baseline = 当前血量`、目标 UUID；设置 `NoAI=true` 与目标，清空 `lastHurtByMob`、全部药水效果、火焰与冰冻 tick，并释放苦力怕乘客。
- 捍卫中每 tick：
  1. `applyHealthGuard` 校正血量；
  2. 若血量 ≤ 0，走 `finishDeath`（亡语 + 移除状态 + `die(generic)`）；
  3. 保持 `NoAI`，清空药水效果、火焰 tick 与冰冻 tick；
  4. 先按 `MaliceEndermanDefenderTarget` 查找存活候选，再回退到 `enderman.getTarget()`；目标失效时清空目标并只在 64 格内重新找候选，找不到就 `exitDefender`；
  5. 当前目标非敌对时，每 `defenderScanIntervalTicks` 扫描一次敌对候选并切换；
  6. 复用 `EndermanManager.combatTick` 执行逼近 / 后撤 / 攻击。
- `exitDefender` 写入 `cooldown = gameTime + defenderCooldownTicks`，清除内存状态与 NBT 目标，恢复 `originalNoAi`，清空目标与 `lastHurtByMob`，释放苦力怕乘客。冷却期间 `tryEnter` 返回 false，但普通战斗分支与空闲搬运照常。
- 目标跑出 64 格不会导致退出：`resolveTrackedTarget` 只要求目标存活且仍是候选，不检查距离；目标死亡 / 消失 / 换维度后才进入“找下一个或退出”的流程。

### 战斗循环与 25% 真伤

- `EndermanManager.combatTick` 通过 `State.defender` 切换差异：捍卫时计时器恒为 0（每 tick 行动一次）；后撤距离使用 `defenderRetreatMin/Max`（默认 8～16）并允许流体 / 空中落点（`isFreeSpot` 在 defender 时只检查建筑高度与碰撞）；传送音效 / 粒子由 `teleportFxCooldown` 按 `defenderTeleportFxIntervalTicks` 限频。
- 捍卫中不执行苦力怕投送与高价值搬运；保留 `prepareSpot` 拆路和 `grabChance` 触发、对当前目标的抓取。
- 逼近成功后的顺序：可选清空目标 `invulnerableTime` → `enderman.doHurtTarget(target)` → 若命中且目标仍存活，`DefenderManager.applyTrueDamage` 读取末影人当前 `ATTACK_DAMAGE`，对目标执行 `setHealth(max(0, health - 0.25 * attack))`；血量归零且目标未移除时调用 `target.die(mobAttack)`。普通攻击已经击杀目标时不再补真伤。
- 每 tick 最多一次传送由 `combatTick` 每 tick 只执行一个阶段（逼近或后撤）保证；逼近与后撤交替，因此默认每 2 tick 攻击一次。

### 减伤、限伤与直接改血守卫

```text
LivingAttackEvent(HIGHEST) → onDefenderAttack
  豁免来源（generic_kill / fell_out_of_world）→ bypassGuard=true，放行
  免疫来源（DROWNING / LAVA / FREEZING / FALL）→ 取消事件
LivingDamageEvent(LOWEST) → onDefenderDamaged
  豁免来源 → bypassGuard=true，原样返回
  R = maxReduction * (1 - health / maxHealth) / (1 - threshold)  （health >= maxHealth 时为 0）
      health <= maxHealth * threshold 时 R = maxReduction
  result = min(amount * (1 - R), maxHealth * defenderDamageCapFraction)
  state.eventLoss += result
```

- 每 tick `applyHealthGuard`：若本 tick 由豁免伤害设置了 `bypassGuard`，直接把当前血量作为新 baseline；否则比较 `baseline - current` 与 `eventLoss + maxDamage`，超出部分回写 `baseline - allowedLoss` 并重置。这样事件伤害按减伤后的结果生效，同时把同一 tick 内绕过事件的额外掉血合并到最多最大血量 10%。
- `clampSetHealthForMixin`（可选 Mixin 调用）：仅服务端、目标为 `EnderMan`、`newHealth < 当前血量`、`defenderStrictSetHealth` 开启、处于捍卫且未豁免时，返回 `max(newHealth, 当前血量 - 最大血量 * defenderDamageCapFraction)`；否则原样返回。
- 开启 Mixin 时 `setHealth` 在调用瞬间被钳制，守卫下一 tick 仍会再核对一次；关闭 Mixin 时直接 `setHealth` 要到下一 tick 才由守卫修正。`/kill` 与虚空不会经过钳制。

### 事件拦截（`DefenderEventHandler`）

| 事件 | 优先级 | 行为 |
| --- | --- | --- |
| `LivingAttackEvent` | HIGHEST | 捍卫者：免疫来源取消；记录豁免来源 |
| `LivingDamageEvent` | LOWEST | 捍卫者：豁免放行，其它按减伤 / 限伤改写 |
| `LivingDeathEvent` | LOWEST | 捍卫者：未豁免且血量 > 0 时取消；血量归零时执行守卫后再决定；真实死亡触发亡语并移除状态；豁免来源直接死亡并触发亡语 |
| `LivingFallEvent` / `LivingKnockBackEvent` | HIGHEST | 捍卫者取消（免疫摔落、清击退） |
| `LivingBreatheEvent` | HIGHEST | 捍卫者保持可呼吸 / 可回气 |
| `MobEffectEvent.Applicable` | LOWEST | 捍卫者拒绝所有效果；当前目标且效果为 beneficial 时拒绝 |
| `LivingHealEvent` | HIGHEST | 当前捍卫目标禁止回血 |
| `EntityTeleportEvent` | HIGHEST | 当前捍卫目标取消 |
| `LivingChangeTargetEvent` | HIGHEST | 当前捍卫目标取消（禁止切换 / 清空） |
| tick（`applyPassives`） | - | 每 tick `removeAllEffects`、火焰 / 冰冻 tick 清零 |

- 目标侧判断 `isCurrentDefenderTarget` 遍历 `DefenderManager.STATES`：目标 UUID 与记录的捍卫目标一致，且对应末影人仍在同世界、未移除、处于捍卫状态。
- 目标侧的 `teleportTo`、直接 `setHealth` 与直接字段修改不经过 Forge 事件，按设计不拦截。

### 亡语

- `triggerDeathrattle` 用 `state.deathrattleDone` 保证每次进入捍卫只触发一次。
- 范围：死者位置 `defenderDeathRadius`（默认 64）球面内的全部候选。对每个候选：`hurt(fellOutOfWorld, defenderDeathVoidDamage)` → 仍 `isAlive` 则 `setHealth(0)` → 仍未移除则 `die(fellOutOfWorld)`。玩家、原版生物、其它末影人不满足候选条件，不受影响。
- 豁免死亡（`/kill` 的 `generic_kill`、虚空）在 `onDefenderDeath` 中直接触发亡语后放行死亡；非豁免路径在 `LivingDeathEvent` 取消 / 守卫后，由 `finishDeath` 触发亡语并 `die(generic)`。

## 持久化键

实体 ForgeData 中使用以下键（全部带 `MaliceEnderman` 前缀，避免与其它模组冲突）：

| 键 | 类型 | 用途 |
| --- | --- | --- |
| `MaliceEndermanCombat` | boolean | 世界保存时是否在自定义战斗中，重载时用于清理 / 恢复 |
| `MaliceEndermanAggroLock` | long | 抓取后的仇恨再锁定截止时间（游戏 tick） |
| `MaliceEndermanNextTheftScan` | long | 下一次高价值方块扫描时间 |
| `MaliceEndermanTheftCooldown` | long | 高价值方块搬运冷却截止时间 |
| `MaliceEndermanDeliveredUntil` | long | 该苦力怕被搬运后的冷却截止时间（记录在苦力怕身上） |
| `MaliceEndermanDefender` | boolean | 世界保存时是否在捍卫状态，重载时用于恢复 / 清理 |
| `MaliceEndermanDefenderTarget` | UUID | 当前捍卫目标 |
| `MaliceEndermanDefenderCooldown` | long | 再次进入捍卫的冷却截止时间（游戏 tick） |
| `MaliceEndermanDefenderOriginalNoAi` | boolean | 进入捍卫前的 NoAI 状态，退出时恢复 |
| `MaliceEndermanDefenderNextScan` | long | 下一次候选扫描的游戏 tick |

## 已知风险

- 战斗时临时 `NoAI` 会阻断末影人原版 AI 以及其它模组挂载在 AI 上的行为；属性、受伤事件、目标读取仍可用。
- 高价值方块扫描是简单的立方体遍历（33×17×33），在大量空闲末影人同时靠近玩家时可能产生性能压力，可通过提高扫描间隔或减少高价值方块范围缓解。
- 双箱子、宠物、牲畜搬运尚未实现。
- 高空摔落对飞行生物、带缓降 / 水桶 / 鞘翅的目标不一定致命；这是原版规则决定的结果。
- 清除目标无敌帧会同时清掉该实体当时剩余的无敌时间，因此附近其它来源的伤害也可能在原本的无敌窗口内生效；关闭 `cancelTargetInvulnerability` 可避免这一点。
- 可选 Mixin 配置 `maliceenderman.mixins.json` 的 `required: true`，注入类始终随 jar 加载；若后续升级 Minecraft / Forge 导致 `LivingEntity.setHealth(F)V` 签名或注入点变化，可能导致启动失败，需要先跑运行时烟测。
- 直接 `discard` / `remove` 目标无法拦截；关闭 Mixin 时同一 tick 内多次直接 `setHealth` 会被守卫合并为最多 10% 最大血量，开启 Mixin 时每次调用即时钳制、守卫仍按 tick 再合并一次。
- 其它模组若在更高优先级取消死亡并留下 0 血，下一 tick 的捍卫守卫可能把 0 血按“允许死亡”收尾并触发亡语，需要在兼容性测试中确认。
- `cleanupRemoved` 在玩家侧移除时不主动清 NBT，以支持区块卸载 / 重载后恢复；若测试发现死亡或丢弃后异常恢复捍卫，优先检查这里。
- 目标侧只拦 Forge 事件：`teleportTo`、直接 `setHealth`、直接改 target 不会被拦；捍卫中玩家不是候选，因此抓玩家 / 苦力怕投送 / 高价值搬运都不活跃。
- 火伤边界：只取消 `LAVA` 与 `DROWN` / `FREEZE` / 摔落；普通 `IN_FIRE` / `ON_FIRE` 仍走减伤限伤，只是每 tick 清火焰 tick。
- 捍卫者的后撤距离按水平 8～16 格抽样，但后撤瞬间的垂直偏移（±1）与目标被击退的位移会让实测 3D 距离略小于 8（开发服务器观测约 7.7～16.5）。
