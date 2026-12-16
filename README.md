# 纸点江山 · Paper Jiangshan

> 折纸为将，以武会友 —— 书桌上的一场纸雕三国
>
> PICO Space Program 2026 参赛作品 · 赛道：PICO Spatial（Android Spatial / Kotlin + Spatial SDK）

一座 1.1 米见方的纸雕城池，摆在你面前的桌面上。二十位纸将、六张纸舆图、会武十三场，
九十秒内能打完一轮完整的「试探 — 交换 — 破纸 — 绝技 — 决胜」。

## 玩法

- **纸墙即血条**：两面纸墙各 32 点耐久，一记重击 18 点，两刀破一面。墙被打穿会在 0.55 秒内被
  按扁到原高的 6%，纸屑沿受击方向飞散、落地反弹，2.8 秒后收缩。不读血条，看墙还在不在。
- **二十纸将**：关羽、赵云、张飞、吕布……直到戚继光，各有筋骨与绝技，分页选将。
- **六张舆图 + 会武十三场**：六章各落一张城，一对一会武拿下新将。
- **三兵三将**：双方各带三名纸兵推中路，武将从侧翼找角度——是卡位，也是挡刀。
- **90 秒一局 / 绝技 8 秒冷却**：一局约十一次绝技机会，「现在放还是留着破墙」是核心决策。

## 操作（手柄）

| 输入 | 行为 |
| --- | --- |
| 右手柄射线 + 扳机 | 指向交互、点选 3D UI、出招 |
| 左摇杆 | 横向走位 |
| X 键 | 跳跃 / 登楼 |
| 握把 | 格挡 |
| B 键 | 绝技 |

## 技术实现

- **渲染**：PICO Spatial SDK 6.1.9 原生渲染（非 WebView 套壳），三套材质（墨黑屋瓦 / 米白墙纸 /
  朱红梁柱），纯顶点色、无贴图。
- **城池**：自研 glTF 烘焙管线导出单文件 glb，静态面约 25.6 万三角面。
- **纸墙**：共享单位盒 + 逐帧变换写入，整帧约 50 个 draw call。
- **纸将**：直接解析原版网页的 `generals.json` 节点树，按十六进制颜色分桶合并、逐三角面算法线，
  以 `MeshResource.createWithMeshModel` 建网格（每位 9~12 块），单层薄片关背面剔除还原双面纸感。
- **3D UI**：选将牌、册页、教程纸牌、结算牌全部为空间中的纸片实体，由射线命中，非叠加平面层。

## 构建与运行

```bash
# 需要 PICO Spatial SDK 6.1.9+、JDK 21、Android SDK
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

发行配置见 [`vibelab.yaml`](vibelab.yaml)；评审说明见 [`docs/REVIEW-NOTES.md`](docs/REVIEW-NOTES.md)。

## 目录

```
app/src/main/java/com/paperzhan/zjs/
  content/      纸将纸模、纸兵、纸墙、兵器、舆图、教程
  PaperStage.kt 场景装配与状态机（屏幕枚举、纸牌布局、HUD）
  PaperDuel.kt  对局逻辑（走位、跳跃、登楼、纸墙耐久、绝技）
docs/           评审与设计文档
assets/         Vibe Lab 物料（图标、海报、详情图、演示视频）
```

## 许可

MIT，见 [LICENSE](LICENSE)。欢迎二次开发。