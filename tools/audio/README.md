# 战斗音效

游戏直接读取 [七个已混音的 OGG](../../src/client/resources/assets/sekiromc/sounds/)。构建和运行均无需调用音效服务。替换声音时可沿用原有文件名和单声道 Vorbis 格式，或在 [sounds.json](../../src/client/resources/assets/sekiromc/sounds.json) 中增加变体。

两个 Python 脚本用于研究和调整混音。它们会覆盖对应的游戏音效，需要 Python、NumPy、SciPy、FFmpeg 及自备录音。生成时使用的原始片段未包含在仓库内。

| 命令（在仓库根目录执行） | 自备输入 | 输出 |
| --- | --- | --- |
| `python tools/audio/parry.py` | `tools/audio/parry-takes/` 下的 `steel1.mp3` 至 `steel4.mp3`，建议各至少 1.5 秒 | 两个 `deflect*.ogg` 和 `art/audio/` 下的对比试听 |
| `python tools/audio/finish.py` | `build/sfx/` 下的 `block0.mp3` 至 `block3.mp3`、`forge0.mp3`、`forge1.mp3`、`forge3.mp3`、`deflect1.mp3`、`deflect2.mp3`、`swing2.mp3` 和 `swing3.mp3` | `finish.ogg` 和 `art/audio/Finish.wav` |

换用录音后需要按声音起点调整脚本中的截取时间和包络。请在 `build/` 之外保存原始录音，Gradle 的 `clean` 会清空该目录。
