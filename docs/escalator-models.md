# 扶梯扩展模型

方速在客户端读取资源包的 `assets/<命名空间>/escalator/*.json`。服务器保存样式标识、参数和计算出的碰撞。联机玩家需要安装模型资源包才能看到对应的贴图和外形。

## 模型坐标

局部 X 横跨扶梯，Y 为竖直方向，+Z 从建造起点指向终点。原点的 Y=0 是踏面。OBJ 用方块单位。Blockbench 新建「自由模型」，模型中 16 单位等于一格。将父组旋转和偏移烘焙到元素，分组名与样式中的 `group` 对应。法线与 UV 随曲面变形保留。透明材质的分组或元素名称可附加 `#exteriortranslucent`，直接引用同一资源包中的 PNG。

- `body` 为可首尾拼接的直梯身，局部 Z 为 0 到模块长度。重复模块的端面截面须重合，移除重复段中间的封口。
- `step` 为一级完整踏步，局部 Z 为 0 到踏步间距。踏面做在 Y=0，每一级沿曲线保持水平。
- `handrail` 为可选的移动扶手带，与梯身相同的 Z 约定。
- `start`、`end` 为可选的固定端板。起点使用 Z=0 到正长度，终点使用负长度到 Z=0。

## 配置

`offset` 是端点从节点中心沿扶梯右方向的偏移（格）。2 格标准型的偏移为 0.5，节点占较左侧那一列。三格净宽内，紧贴左墙的 1.5 格样式偏移为 +0.25，节点放左墙旁。紧贴右墙的样式偏移为 −0.25，节点放右墙旁。两条扶梯按同一安装方向选点，运行方向可分别设定。

各部件的 `collision` 为局部盒列表，每个盒依次填写最小 X、Y、Z 和最大 X、Y、Z。踏步至少有一个从 Z=0 连续覆盖至模块末端、顶面为 Y=0 的盒。X 坐标必须位于梯宽以内。速度单位为格每秒。

```json
{
  "content": [
    {
      "id": "example:escalator",
      "name": "Example",
      "model": "example:escalator/escalator.bbmodel",
      "width": 1.5,
      "offset": 0,
      "speed": 1,
      "parts": {
        "body": {"group": "body", "length": 1, "collision": [[-0.75, -0.125, 0, -0.625, 0.875, 1]]},
        "step": {"group": "step", "length": 0.25, "collision": [[-0.625, -0.125, 0, 0.75, 0, 0.25]]}
      }
    }
  ]
}
```

内置的 `escalator_2.bbmodel` 和 `escalator_1_5.bbmodel` 都能在 Blockbench 中编辑。使用 OBJ 扩展时，将 `model` 指向 `.obj`，按同样的坐标、尺寸和模块规则使用 `g body`、`g step` 等分组导出。无贴图材质使用 `usemtl _`，其他材质遵循方速现有 OBJ 贴图约定。

可直接安装 [BBModel 样例资源包](examples/escalator-bbmodel)。
