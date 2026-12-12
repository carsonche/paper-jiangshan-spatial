# 《纸点江山》PICO Spatial SDK 移植说明

> 目标平台：PICO OS 6 / PICO 4 Ultra，Spatial SDK 6.3.4，Kotlin + Compose DSL + ECS。

## 1. 为什么要做"资产桥"

网页版的纸城不是模型文件，是 JS 里 `box()` 现拼出来的一堆方块 + 顶点色。Spatial SDK 的 3D 内容
要么走 Spatial Editor 编出来的 `.usda`/`.bundle`，要么走 `Entity.load()` 直接吃 `glTF`/`USD`/`OBJ`/`STL`/`FBX`。
**后者意味着：不用打开编辑器重搭一遍场景，把网页那边已经建好的纸城导出成 `.glb` 就能直接进头显。**

所以第一步不是写 Kotlin，而是给网页工程加一个导出分支：

```
纸点江山-VR/src/glb-bake.js     手写的最小 glTF 2.0 烘焙器（POSITION/NORMAL/COLOR_0/TEXCOORD_0 + 索引 + 内嵌 PNG 贴图）
纸点江山-VR/src/main.js         ?export=1 时把 world 整棵树烘焙成 .glb，POST 给本地一个接收服务
```

产物 `paper_city.glb`：

| 项 | 值 |
|---|---|
| 体积 | 30.0 MB（顶点色按 UNSIGNED_BYTE 归一化存，比全 FLOAT 省 6.4 MB） |
| 三角面 | 256,432 |
| 顶点 | 759,216 |
| mesh / primitive | 1 个 mesh、17 个 primitive |
| 材质 | 17 个（同一张宣纸贴图，不同 baseColorFactor） |
| 包围盒 | 42.2 × 6.2 × 22.8（场景单位） |
| glTF 扩展 | 无（`extensionsUsed: none`，SDK 侧最不容易踩坑） |

校验用 `gltf-transform inspect` 跑过，结构合法。

> 导出时把 z 方向按 `floorZ` 归零，所以模型的水平中心就在原点，SDK 侧只需要一次缩放 + 一个 y 偏移。

## 2. 工程结构

```
app/src/main/
├── assets/model/paper_city.glb          纸城（30 MB）
├── java/com/paperzhan/zjs/
│   ├── Main.kt                          入口：DefaultWindowContainer（Volumetric 960³）
│   ├── platform/                        模板自带（SpatialApplication / LaunchActivity）
│   └── content/
│       ├── PaperStage.kt                SpatialView：加载纸城、放两个纸将、挂 HUD、每帧同步
│       ├── PaperDuel.kt                 纯 Kotlin 战斗逻辑（零 SDK 依赖，可单测）
│       ├── PaperGeneral.kt              用方块拼纸将（12 个盒子 ≈ 144 面）
│       └── PaperHud.kt                  空间 HUD（血量/连击/气条/四个操作键/结算）
```

分层理由：**手感逻辑不碰 SDK**。`PaperDuel` 里全是数值和状态，桌面上先跑通再进头显调表现；
`PaperStage` 是唯一把状态翻译成 `TransformComponent` 的地方（`syncScene`），
出错时只看这一个函数。

## 3. 关键参数

| 常量 | 值 | 含义 |
|---|---|---|
| `CITY_SCALE` | 0.014 | 42 单位宽的城市 → 约 59 cm 的桌面沙盘 |
| `CITY_Y` | -0.10 | 沙盘整体下移，给 HUD 留上方空间 |
| `GROUND_Y` | -0.0916 | 纸面战场高度，纸将脚底站这里 |
| `GENERAL_SCALE` | 0.52 | 纸将按 2.4/42 的真实比例再放大一半，沙盘上也看得清 |
| `PLAYER_X` / `ENEMY_X` | ∓0.132 | 两将对峙间距 ~26 cm |
| `HUD_SCALE` | 0.72 | 520×300 dp 的纸牌在空中的大小 |

## 4. 性能账

PICO 官方给 VR 的预算：同屏三角面 ≤ 100 万、draw call 尽量 <150、避免动态阴影和全屏后处理。
这一版的实际数字：

- **三角面**：纸城 25.6 万 + 纸将 288 + 刀光/纸盾 ~100 ≈ **25.7 万**，占预算 1/4。
- **draw call**：纸城 17 个 primitive + 两个将各 12 个盒子（共用 mesh/material，实际批次更少）≈ **40 上下**。
- **材质**：3 类（我方纸红 / 敌方墨青 / 炭黑），全部 `PhysicallyBasedMaterial` 纯漫反射、粗糙度 0.94。
- **光照**：不自己打灯，用容器默认环境光；**没有实时阴影、没有后处理、没有透明排序压力**
  （透明只用于 HUD，且 HUD 是 2D attachment 不是 3D 面片）。
- **30 MB 资产**：一次 `Entity.load` 进内存，之后每帧只是变换。

真正的风险不在面数，在**填充率**：如果沙盘被摆得很近、占满视野，25 万面全屏过绘制照样掉帧。
所以容器用 `VolumeBasePanelType.Default` + 不做全屏面片，建议实机时把沙盘放在 0.6~1.0 m。

## 5. 和网页版的对照

| 网页版（Three.js / WebXR） | Spatial 版 |
|---|---|
| `world` 组缩放 + 桌子 | 一个 `Entity` + `TransformComponent.scaleBy` |
| 31 ms 限帧 + 画质自适应 | 逻辑固定 30 Hz（`LaunchedEffect` + `delay(33)`），渲染交给 SDK |
| HUD 用 CanvasTexture 贴到平面上 | HUD 用 `AttachmentPanel`（真 2D，不占 3D 面） |
| 手柄 axes / 扳机 / 握把 | Compose 可点击按钮（注视 + 捏合），后续可换 `detectSpatialDragGesture` |
| 纸屑、光照、阴影 | 全部省掉，靠姿态（前冲/后仰/倒地）和贴图表达 |

## 6. 编译验证

云主机上已经把工具链装齐，`./gradlew :app:assembleDebug` **编译通过**，产物：

```
app/build/outputs/apk/debug/app-debug.apk     37 MB（30 MB 是纸城资产）
package: com.paperzhan.zjs   minSdk 35   targetSdk 35
```

工具链位置（自己复现时用）：

| 组件 | 路径 / 版本 |
|---|---|
| JDK | `/home/user/tools/jdk-21.0.13.1+2`（Temurin 21，AGP 8.13 要求 17+） |
| Android SDK | `/home/user/tools/android-sdk`（platform 35 / build-tools 35.0.0） |
| Gradle | 8.13（wrapper 自动下载） |
| PICO Spatial SDK | 6.3.4，来自模板里已配好的 `https://artifact.bytedance.com/repository/Volcengine` |

构建命令：

```bash
export JAVA_HOME=/home/user/tools/jdk-21.0.13.1+2
export ANDROID_HOME=/home/user/tools/android-sdk
./gradlew :app:assembleDebug
```

编译过程中踩到的两个 SDK 事实（网上的示例代码里没写全，靠 jar 反查确认）：

- `Color4` 的属性是 `red / green / blue / alpha`，不是 `r / g / b`；
- `AttachmentPanel` 是 `AttachmentPanelBuilder` 的成员函数（`attachments = { }` 的接收者），
  不需要 import，直接调。

## 7. 没验证的部分（重要）

1. **没有真机**。云主机没有 PICO 设备，`pico-cli device list` 报 `ADB_NOT_FOUND`，也没装模拟器。
   所以帧率、加载耗时、HUD 在 0.6 m 处是否清晰，全部未实测。
2. **交互是占位**。当前靠 HUD 上的四个按钮（点击），网页版的摇杆移动、`扳机/握把/A/B/X/Y`
   映射还没搬。想做成"手柄直接打"，下一步接 `com.pico.spatial.ui.sense` 的控制器输入。
3. **纸将不是骨骼动画**。方块各自转欧拉角做假动作，够用但不精细；要真动作得上 Spatial Editor 的 Timeline。
4. **30 MB 单文件加载**。首次进场景可能有 1~2 秒白屏，需要的话可以做 Draco 压缩
   （SDK 文档明确支持 `KHR_draco_mesh_compression`，30 MB 能压到 2~3 MB）。

## 8. 下一步优先级

1. 真机跑一次，量 `Entity.load` 的加载时间和稳定帧率；
2. 接手柄输入（替掉 HUD 按钮）；
3. Draco 压缩资产；
4. 纸将换骨骼动画 / 上 Spatial Editor 做 Timeline；
5. 多地图（网页版有 6 张）——每张导一个 `.glb`，按需加载。

---

## 6. 逻辑层：与网页版 `src/main.js` 的对齐表

`content/PaperDuel.kt` 已整体重写，不再是"看着像"的简化版。

| 规则 | 网页版真值 | Kotlin 实现 |
|---|---|---|
| 单局时长 | `roundSeconds 90` | `ROUND_SECONDS = 90f` |
| 玩家血量 | 100 | `MAX_HP = 100f` |
| 敌将血量 | 三档 100 / 110 / 125 | `TIERS[i].hp` |
| 敌将伤害系数 | .82 / 1.0 / 1.10 | `TIERS[i].damage` |
| 敌将格挡率 | .30 / .55 / .72 | `TIERS[i].defend` |
| 敌将闪避率 | .20 / .38 / .48 | `TIERS[i].dodge` |
| 敌将出手间隔 | .72 / .42 / .28 | `TIERS[i].interval` |
| 敌将起手前摇 | .90 / .78 / .68 | `TIERS[i].windup` |
| 兵器伤害 | 关 12 / 赵 9 / 张 15 / 吕 17 / 岳 11 | `HEROES[i].damage` |
| 攻击冷却 | 各自 `period` .68/.52/.80/.94/.64 | `attackCd = playerHero.period` |
| 格挡减伤 | `×guardFactor` = .25 | `playerHero.guardFactor` |
| 精准格挡 | `guardTime < .23` → 0 伤害 + 敌将 stun .3 + 己方 parry 3 | `PERFECT_GUARD = 0.23f`，`parry = 3f` |
| 闪避 | 持续 .32、冷却 1.2、闪避中 0 伤害 | `DODGE_DURATION / DODGE_COOLDOWN` |
| 连击窗口 | `elapsed - lastHit < 3` | `COMBO_WINDOW = 3f` |
| 连击计数 | 只在自己造成伤害时累加 | `applyDamageToEnemy` 内累加 |
| 绝技冷却 | `specialCooldown 8` | `SPECIAL_COOLDOWN = 8f` |
| 纸墙 | 墙 32 血、每刀 18、打穿 `brokenCount++` | `WALL_HP = 32f` / `WALL_HIT = 18f`，两面墙各自计数 |
| 胜负 | 时间到比血量百分比，差 <0.001 判平 | `p >= e` → 胜（差极小按胜处理） |
| 计时结束即结算 | `main.js:246` | `tick()` 里 `timeLeft <= 0` 结算 |

**仍未移植**（明确列出，避免误以为"全齐了"）：三兵部队 `spawnArmy`、建筑群与屋顶跳 `climbable/leap`、20 种绝招的差异化效果（现在统一为三段斩）、30 把兵器换装、6 张地图与剧情章节、第 6 位"自绘纸将"。

## 7. 程序化造几何：能不能不依赖 30MB glb

结论：**脚本可以，shader 不行。**

已验证可用（`javap` 逐条核对 6.3.4 签名，并已编译通过）：

- 内置几何：`MeshResource.createBox / createSphere / createCylinder / createCone / createCapsule / createPlane / createTorus / createVideoPanel`
- 任意网格：`RawMeshDescriptorBuilder().vertexCount().indexCount().indexType().isDynamic().streamLayout(RawMeshStreamLayout(slot, baseOffset, stride)).streamAttribute(RawMeshStreamAttribute(attr, 类型, normalized, offset, slot)).addSubMesh(offset, count, minIndex, 材质名, PrimitiveType.TRIANGLES).build()`
- 填数据：`RawMesh.create(desc)` → `populateVertexBuffer(i) { buf: ByteBuffer -> true }` / `populateIndicesBuffer { ... }` → `MeshResource.createWithRawMesh(raw, "name")`
- 动态网格改顶点：`MeshResource.updateRawMeshVertexBuffer(i) { buf -> ... }` + `isDynamic(true)`
- 顶点色：`MeshVertexAttribute.COLOR` + `MeshVertexAttributeType.UBYTE4`（normalized），与网页版 vertexColors 路线一致
- 批量摆同一网格：`MeshInstancesResource.create(name, capacity)` + `addInstance(...)`，一个 draw call 铺地砖

**做不到**：应用层没有自定义 vertex/fragment shader 的入口。`ShaderGraphMaterial` 只能加载编辑器里做好的 Shader Graph 资产、再 `setParameter("名字", 值)`；`MaterialFactoryRegistry` 只是资产转换注册表，不接收 shader 源码。所以"用 shader 在 GPU 里程序化生成方块"这条路在 Spatial SDK 上是堵死的。

PoC 在 `content/PaperMeshFactory.kt`：一个 24 顶点 / 36 索引、带顶点色与程序化 UV 的纸方块，939 字节顶点+索引数据，粒度比 glb 里的方块小两个数量级。`PaperStage.kt` 里 `RAW_MESH_PROBE` 常量控制是否加进场景，**默认 false**——因为只做到编译验证，没真机确认渲染，贸然打开有初始化失败导致黑屏的风险。

## 8. 破纸效果：按原版时间轴重做（`content/PaperWall.kt`）

上一版只是把整面墙旋转 88° 放倒，属于占位实现。现在对齐 `main.js:351 / 447` 的行为：

| 原版行为 | 原版参数 | Kotlin 实现 |
|---|---|---|
| 受伤时墙折翻开 | `rotation.y = (1-hp/maxHp) * .5 * ±1` | 12 片纸折，`open = (1-hpRatio) * 0.55`，正负交替 |
| 打穿时向外飞散 | `out*(.7+seed*.8)` + 向上 `.6+seed*1.4` + 自旋 | 换算到微缩尺度：外抛 5–10cm/s、上抛 8–18cm/s、自旋 6–8 rad/s |
| 重力积分 | `vy -= dt*4.0` | `vy -= dt*0.5`（微缩尺度） |
| 落地反弹 | `v *= .8`（水平 `*.94`） | `vy = -vy*0.8`，水平 ×0.85 |
| 收缩消失 | 2.8s 起缩、4.1s 隐藏 | 同时间轴，`setScaleVector` + `isVisible` |
| 地基塌缩 | `foundation.scale.y → .06` | 未做（纸墙没有地基子件） |
| 纸屑 | `scraps()` 喷 6 / 22 片 | 未做（片数换观感，先用 12 片主体折散） |

代价：每面墙 4×3=12 片，两面共 24 个实体 = **24 个 draw call**（PICO 的预算是 150 以内，可接受）。12 片共用同一份 `MeshResource`，顶点数据只占一份。

## 9. 两套规则预设（`PaperDuel.Rules`）

你认可的两条固定保留：**90 秒单局**、**8 秒绝技冷却**。其余做成开关：

```kotlin
PaperDuel(rules = PaperDuel.Rules.VR_HAND)      // 默认：上一版手感
PaperDuel(rules = PaperDuel.Rules.WEB_FAITHFUL) // 完全照网页版
```

| 项 | VR_HAND（默认） | WEB_FAITHFUL |
|---|---|---|
| 伤害 | 固定 6 | 按兵器 9–17 |
| 格挡减伤 | ×0.18 | ×0.25（各将 `guardFactor`） |
| 精准格挡 | 关闭 | `guardTime<0.23` 归零 + parry 3 |
| 连击窗口 | 1.15 秒 | 3 秒 |
| 敌将 | 单档（100 血 / 间隔 0.60 / 前摇 0.85） | 三档 100/110/125 |

改一行就能切，方便你真机上打完一局再定。

## 10. 降 draw call：24 个实体 → 2 块动态网格（`content/PaperWalls.kt`）

上一版为了逐片折散，把墙拆成 24 个独立 `ModelEntity`，代价是 24 个 draw call。现在换成另一条路：

**把所有纸片烘进一份 `RawMesh`，每帧在 CPU 上解算物理、整体重写顶点缓冲。**

| 项 | 上一版 | 现在 |
|---|---|---|
| 实体数 | 24（12 片 × 2 面） | 2（纸色批次 + 炭色批次） |
| draw call | 24 | **2** |
| 逐片折散 | 有（靠实体变换） | 有（靠顶点重写） |
| 地基塌缩 | 无 | 有（`baseSquash` 0.55s 压到 6%） |
| 纸屑 | 无 | 有（每面 12 片，炸开后落地衰减） |
| 每帧上传 | 24 次变换 | 1200 顶点 × 36B ≈ 43KB，30Hz ≈ 1.3MB/s |

实现要点：

- `RawMeshDescriptorBuilder().isDynamic(true)` —— 声明这块网格每帧会变；
- 顶点格式仍是 `POSITION(FLOAT3) / NORMAL(FLOAT3) / COLOR(UBYTE4) / UV0(FLOAT2)`，步长 36；
- 每帧 `updateRawMeshVertexBuffer(0) { dst -> ... }` 把整块缓冲重新灌进去，索引只生成一次；
- 一个盒子 6 面 × 4 顶点 = 24 顶点 / 36 索引，硬边走面法线（纸片要棱角，不做平滑）；
- 不可见的纸屑不删、不 toggle 可见性，直接把 scale 写 0（退化成零面积三角形，光栅化阶段直接丢弃）。

两套材质分开是因为纸屑要深灰、纸墙要米色：一份网格只能挂一个材质，所以要 2 个 draw call。如果哪天肯把纸屑也做成米色，能进一步压到 **1 个 draw call**。

**验证状态**：编译通过（第 11 次构建）。`isDynamic` + `updateRawMeshVertexBuffer` 的运行时行为没有真机验证过——这是这个方案唯一的风险点。如果上机发现墙不显示或顶点花掉，回退方式是把 `MeshBatch` 换成逐实体（就是上一版的做法），逻辑层 `PaperWalls` 的物理解算可以原样留用。
