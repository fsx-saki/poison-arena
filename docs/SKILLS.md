# 技能 / 效果 / 特效库

一套数据驱动的技能体系。目标是：**加一个新技能 = 写一行数据**，服务端执行、客户端预览、特效播放三处都自动跟上，不再到处写 switch。

```
Skill.java     一个技能的不可变数据（释放方式 / 形状 / 数值 / 效果位 / 特效）
Skills.java    注册表：15 个角色各一条，同时导出给 UI 用的名字 / 说明 / 冷却
Fx.java        特效库：编号 + 贴图种类 + 主色 + 粒子数量，服务端与客户端共用
World.castSkill  通用执行器：按 mode 解释数据，按 effects 结算效果
GameView.previewSkill  按同一份数据画拖动预览
GameView.playVfx       按 Fx 配方选贴图、染色、喷粒子
```

## 一条技能数据长什么样

```java
new Skill.Builder(World.W_DOGE, "狂吠", "不管连击，直接来一发爆发吼", 12f)
        .mode(Skill.MODE_AREA).shape(Skill.SHAPE_FAN)
        .range(280f).half(100f).dmg(24f).knock(220f).interrupt()
        .vfx(Fx.SHOCK).recover(1.15f)
        .build(),
```

含义：以自己为圆心、前方 ±100° 的扇形，280 半径，24 伤 + 220 击退 + 打断对方前摇，放完自己有 1.15 秒后摇，视觉上播 `Fx.SHOCK`（声波）。

## 释放方式 mode

| mode | 行为 | 用到的字段 |
| --- | --- | --- |
| `MODE_AREA` | 范围立即生效 | `shape` / `range` / `half` |
| `MODE_PROJECTILE` | 打出一组弹体 | `shots` / `spread` / `speed` / `life` / `radius` / `pierce` / `bounce` / `bulletSpecial` |
| `MODE_LOB` | 抛物线群（榴弹） | `shots` / `spread` / `range` / `rangeStep` / `radius` |
| `MODE_ZONE` | 面前铺地面区域 | `shots` / `range` / `rangeStep` / `zoneR` / `zoneT` |
| `MODE_BLINK` | 瞬移 + 落点范围 | `range` / `radius` |
| `MODE_DASH` | 冲刺（撞人伤害） | `speed` / `dashT` / `shots`（段数） |

形状 `shape`：`SHAPE_SELF`（以自己为圆心）、`SHAPE_FAN`（前方扇形，用 `half` 半角）、`SHAPE_POINT`（前方 `range` 处为圆心）、`SHAPE_RADIAL`（四周均匀撒）。

## 效果位 effects

用 builder 的快捷方法会自动置位，例如 `.dmg() / .knock() / .slow() / .stun() / .disarm() / .heal() / .mark() / .reveal() / .zone() / .interrupt()`。
执行器在 `World.hitArea` 里统一结算，新技能只要组合这些位就行。

| 位 | 效果 |
| --- | --- |
| `E_DMG` | 扣血（走 `World.damage`，所以临时血、无敌、伤害统计都自动生效） |
| `E_KNOCK` | 从中心向外击退 `knock` |
| `E_SLOW` | 减速 `slowT` 秒 |
| `E_STUN` | 眩晕 `stunT01/100` 秒 |
| `E_DISARM` | 缴械（不能开枪） |
| `E_HEAL` | 给自己回 `heal` 血 |
| `E_MARK` | 挂「审判」印记 `mark` 层 |
| `E_REVEAL` | 显形 `revealT` 秒（草丛里也看得见） |
| `E_INTERRUPT` | 打断对方前摇/蓄力 |
| `E_ZONE` | 以自己为中心留一片地面区域（`zoneR` / `zoneT` / `zoneSlow`） |

## 特效库 Fx

服务端只说「在哪个点、放哪个特效、多大」，一个 int 打包（低 4 位编号、高 3 位 0.5~4 倍大小）：

```java
addEvent(EV_VFX, x, y, Fx.pack(Fx.WATER, 1.6f));   // 水花，1.6 倍
```

客户端 `GameView.playVfx` 查 `Fx.TABLE` 的配方：用哪张贴图、什么主色、喷几颗粒子。`Fx.TABLE` 里一条就是：

```java
new Spec(Fx.WATER, "水花", S_RIPPLE, 1.10f, 0xFF9FE8FF, 0xFFE1F5FE, 16, true)
//  编号      名字      贴图      基础缩放  主色        粒子色       粒子数  贴地
```

新增特效：在 `Fx` 加一个编号 + 一条 `Spec`，客户端 `fxTex()` 里把 `S_*` 映射到具体 drawable 即可。特效编号用不完 16 个时都塞得下。

## 拖动预览

`GameView.previewSkill` 只读 `mode / shape / range / shots / spread / speed / life / radius / zoneR`，
所以改了数据范围圈自动跟着变，不用两边改。普攻预览仍按武器表算。

## 加一个技能的三步

1. 在 `Skills.ALL` 写一行数据（挑 mode / shape / 数值 / 效果 / vfx / 后摇）
2. 需要新视觉就在 `Fx.TABLE` 加一条配方
3. `bash tools/logic-test.sh`：测试会逐个角色放一遍技能，检查冷却、范围效果和特效编号

真的需要全新机制（比如「链式弹跳三次衰减」），再往 `World.castSkill` 的 switch 里加一个 mode 分支，同时补一条测试。

## 已知注意点

- **静态初始化顺序**：`World.SKILL_NAME` 是 `Skills.NAME` 的视图，所以 `Skills` 的静态块里不能碰 `World` 的运行时字段，否则会踩 `World -> Skills -> World` 的循环初始化。
- **伤害与特效同步**：伤害在 `hitArea` / `applySlashHit` 里结算，特效事件和伤害在同一帧发出；不要用「命中顿帧丢弃快照」那种做法，会让整体特效延迟。
- **训练营**：`mode == MODE_TRAINING` 时每帧把技能冷却清零，木桩固定 300 血并在原地复活。
