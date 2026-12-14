# 折锋动作工作台

## 生成可编辑的 Blender 工程

仓库保存动作 JSON 和生成脚本。用 Blender 5.3.1 从项目根目录执行下面的命令，将读取当前动作并写入 `art/Duel.blend`。已有工程请先另存改稿。若 `blender` 不在 PATH，请换成可执行文件的绝对路径。

```sh
blender --background --factory-startup --python-exit-code 1 --python tools/animation/studio.py
```

打开生成的工程，按空格播放或拖动时间轴。前两段是卫士自己的右上斜斩和左起横扫。每段开头有动作名，圆点标出命中帧。工程以 60 FPS 播放，每个游戏刻占 3 帧。工作台用纯色护甲和几何面部做预览，游戏使用像素贴图。行走叠加、动作打断、转场和角色位移由客户端或战斗逻辑处理。

## 编辑后导出

在 Blender 的大纲视图选中 `Fighter`。打开视图叠加，切到姿态模式，编辑相应骨骼的局部旋转，整体平移由 `root` 负责。手臂和膝盖已用双骨 IK 烘焙为关键帧。调整手部时需检查双手是否仍然握住刀柄。每段的起始帧和长度保存在场景自定义属性 `takes`，只移动时间轴标记不会改变分段。建议将改稿另存为 `art/Take.blend`。

下列 PowerShell 命令从项目根目录运行。这里采用 Microsoft Store 版 Blender 的命令行别名，常规安装可将 `$blender` 改为可执行文件路径。生成器已用 Python 3.13、NumPy 2.5.5、SciPy 1.18.1、Blender 5.3.1 验证。构建和运行 Mod 无需安装这些工具。

```powershell
$blender = "$env:LOCALAPPDATA\Microsoft\WindowsApps\blender-launcher.exe"
$studio = (Resolve-Path tools/animation/studio.py).Path
python -m venv build/animation-env
$python = (Resolve-Path build/animation-env/Scripts/python.exe).Path
& $python -m pip install numpy==2.5.5 scipy==1.18.1
& $blender --background (Resolve-Path art/Take.blend).Path --python-exit-code 1 --python $studio -- export
& $python tools/animation/choreography.py --edited art/edited.json
```

第一步导出每个整数帧和附加关键帧。第二步更新游戏资源 `src/main/resources/assets/sekiromc/motions.json` 与 `arcs.json`。每个攻击动作在命中时刻前后各 1 刻，每 0.25 刻采样一次，依次记录刀根和刀尖相对于脚下中心的右、上、前坐标，单位为格。修改时长要同步 `Action.java` 和 `choreography.py` 中的时长与命中时间。

## 仅重算命中轨迹

刀身以护手处为起点，玩家和持刀卫士长 24 个模型像素，岚弦长 26 个模型像素。沿刀身的局部 Z 坐标从 −2 延伸到 −26 或 −28。两种轨迹都按每像素 `0.9375 / 16` 格保存，岚弦的 1.12 倍实体缩放由游戏在碰撞与渲染时应用一次。

调整长度时，保持 `DuelGeometry`、`choreography.py`、`boss.py` 及 `studio.py` 的模型尺寸一致。以下命令直接读取现有动作文件，分别重算 `arcs.json` 和 `boss_arcs.json`，保留动作与 Blender 工程。

```powershell
& $python tools/animation/choreography.py --arcs-only
& $python tools/animation/boss.py --arcs-only
```

## 从原始设计重新生成

以下命令会覆盖两个 JSON 及 `art/Duel.blend`，先保存改稿。附加 `-- movie` 会同时重做 `art/Duel.mp4`，需要 FFmpeg 支持 libass 和 libx264。单独重建 Blender 工程可去掉最后两个参数。

```powershell
& $python tools/animation/choreography.py
& $blender --background --factory-startup --python-exit-code 1 --python $studio -- movie
```

## 岚弦与玩家应对动作

岚弦使用独立的动作表。沿用上面的 Python 环境，在项目根目录运行以下命令即可重新生成，无需打开 Blender。

```powershell
& $python tools/animation/boss.py
```

脚本复用 `choreography.py` 的双骨 IK，覆盖 `src/main/resources/assets/sekiromc/boss_motions.json` 和 `boss_arcs.json`。现有的 `Duel.blend` 和 19 段半速预览只对应基础动作，修改或重建它们不会影响岚弦。

| 动作 | 时间点（游戏刻） |
| --- | --- |
| `BOSS_LEFT`、`BOSS_RIGHT` | 从玩家视角看，左上斜斩在第 10 刻命中，右起横斩在第 9 刻命中 |
| `LEAP_CUT`、`RED_THRUST`、`RED_SWEEP` | 第 19 刻双手落地重击，第 15 刻突进，第 16 刻旋身低扫 |
| `BOW_POWER`、`BOW_ROLL`、`ROLL_CUT` | 蓄力射击在第 29 刻放箭。翻滚射击在第 12 刻放箭，第 16–22 刻团身翻滚。接续的斜斩重新计时，在第 9 刻命中 |
| `BOW_VOLLEY` | 第 14、18、22、31 刻放箭 |
| `FLURRY` | 第 9、17、33、40、46、50、54、58、73 刻命中，轨迹分别存为 `FLURRY_0` 至 `FLURRY_8` |
| `PIN` 和 `PINNED` | 玩家第 3 刻落脚，岚弦同时压低身体 |
| `STOMP` 和 `CRUSHED` | 玩家第 1–2 刻下蹬后弹起，岚弦低头下压 |
| `LEAP_BLOCK` 和 `HEAVY_BLOCK` | 玩家重挡后退两步。格挡跳劈在第 10 刻收稳，格挡蓄力箭在第 16 刻收稳 |

在 `boss.py` 的 `CLIPS` 中按游戏刻调整姿势。弓身跟随左手，弦跟随右手，两个锚点都在前臂局部坐标 `(0, 4.5, 0)`。服务器控制跳跃与水平移动，骨架控制收腿和翻滚。近战轨迹沿用基础采样频率。脚本会检查时间顺序、刀长、命中位置与挥动方向。修改时长和命中刻时，同步更新 `DURATIONS`、`STRIKES` 或 `FLURRY` 以及 `Action.java`。放箭时机还需与 `Action.releaseArrow` 对齐。
