# EntityStudio 简体中文术语表

翻译 `zh_cn.json` 时照这张表用词（`./gradlew langExport` → 翻译 → `./gradlew langImport`，见 `gradle/lang.gradle`）。
原则：**UE 官方中文本地化怎么叫就怎么叫**（UE 5 编辑器中文界面 / 中文文档），UE 没有的按 Unity 中文版，再没有的按
Minecraft 官方中文。宁可一致，不要每处各想一个词。

## 写法

- 简洁、自然的中文，意思对就行，不要逐词硬译；英文原文句式很"书面"（破折号、倒装），译成顺的中文。
- 中文标点（，。：；（）！？），但代码、键名、数字、单位、文件路径保持 ASCII。英文破折号 `—` / ` - ` 译成 `——` 或改写成逗号/冒号。
- 不用 emoji（⚠️ ⭐ ⏸ 之类）：英文的警告写成文字 `Note:` / `Important:`，译成「注意：」/「重要：」；英文原文里还有 emoji 的，报给维护者改英文。
- **原样保留**：`%s` `%1$s` 这类占位符（个数、编号必须和英文一致，顺序可以调）、`§` 颜色码、`\n` 换行、
  代码标识符（`QueueNextMode`、`SetMorphTarget`、`bRemoveZeroWeight`）、源码位置（`SkeletalMeshComponent.cpp:4042-4054`）、
  按键名（`Shift`、`Alt`）、命令（`/es mount …`）、产品名（Unreal、Unity、Minecraft、LDLib2、KilaGraph、Photon、Iris、GAS、Mover）。
- 说明里不提别的引擎（Unreal / Unity 等）：用户 2026-11-14「我们应该是自己把功能说明清楚，而不是让用户自己去看 unreal unity 的实现」。
  英文原文若还有这类对照，译文照样去掉并直接说清功能，同时报给维护者改英文。
- 布尔引脚说明里的 "On: … / Off: …" → "开：… / 关：…"。
- 节点标题、字段名用短词（UI 空间有限），`Get X` → `获取X`，`Set X` → `设置X`，`Is X` / `Has X` → `是否X` / `是否有X`，
  `On X`（事件）→ `当X时` 或 `X时`，`Break X` → `拆分X`，`Make X` → `构建X`，`Add X` → `添加X`，`Remove X` → `移除X`，
  `Clear X` → `清除X`，`Find X` → `查找X`，`Play X` → `播放X`，`Stop X` → `停止X`。
- 描述里提到别的节点/字段时，用它在本表或已翻译条目里的中文名；实在拿不准就保留英文名。
- 单独一个英文字母 / 轴名（A、B、X、Y、Z、W、R、G）不译。
- **Actor 不译**（UE 中文版就保留 Actor）：`Sphere Overlap Actors` → `球体重叠 Actor`；说明文字里的 body 才是"身体"。
- 事件节点：`Event X` → `事件X`（不加空格，= UE 的"事件开始运行"）；Begin Play / End Play → 开始运行 / 结束运行；Tick → 每 tick。
- `Queue X` → `排入X`（说明里 Mover 的 queue 动词也说「排入」，不用「排队」）；Details（面板）→ 细节（不用「详情」）；Set By Caller → 参数（11-21 改：界面一律叫参数——「效果参数」「命中参数」、数值来源「来自参数」、节点「设置效果参数」「获取命中参数」；英文界面叫 Parameter；Java 代码和 @implNote 照旧用 UE 名字）。
- 已定的个别词：montage segment → 区段；Anim Dynamics 的 Body → 刚体；Look At → 注视；collision Block → 阻挡（盾牌的 block 才是格挡）；
  Collision Profile / Preset → 预设；片段编辑器里的 duration → 时长（GAS 的仍是持续时间）；FOV → 视场角。
- 预制体挂在实体上的 mount（`/es mount`、`body` 那种挂载位）→ 挂载点；骑乘关系的 mount → 骑乘。Timer → 定时器；Label → 标注（Tag 已是标签）；
  Count → 计数、Amount → 数量；同名单复数节点用「多个 / 所有」区分（添加多个 Gameplay 标签、查找所有对象）。
- 骑的那个 mount（马、载具）→ 坐骑；vertical（方向）→ 竖直（"垂直"只用于"垂直于"）；landing → 着地；dedicated server → 专用服务端；
  插值 Step → 步进；ID 大写。**检视面板的字段名和同一属性的脚本成员名必须同一个词**（两边各有一个键，翻的时候对照）。
- 寻路的 capability（会不会游泳、爬梯、开门）→ 能力（GAS 的 ability 是技能，别混）；query filter → 过滤器。
  导航的 region（按连通性分的组，doc 50 §5.12）→ 分组（和导航的 area 区分开，别都叫"区域"）。
  navigation invoker → 导航调用器（UE 中文版作「导航触发器」，但触发器在这里已是 Enhanced Input 的 trigger）；
  AI 的 focus → 聚焦、focal point → 焦点；strafe → 横移。
- 手写节点的引脚标签键是 `kg.pin.<端口 id>`（KilaGraph 的约定，所有节点共用一个词）；脚本成员的参数标签是 `es.pin.<参数名>`。
  id 和 KilaGraph 的撞了、意思又不同的（`level` 我们是等级、KG 是世界），节点上写 `display = "es.pin.<id>"` 用自己的键，别改共享键的译法。

## 通用

| English | 中文 |
|---|---|
| prefab | 预制体 |
| simulation / simulate（编辑器的 Play，doc 63；不是联机的 simulated proxy） | 仿真 |
| asset | 资产 |
| resource | 资源 |
| source model | 源模型 |
| component | 组件 |
| object (ESObject) | 对象（不用「物体」） |
| tree (object tree) | 对象树 |
| entity | 实体 |
| body (an entity's) | 身体 |
| script | 脚本 |
| graph | 图表（不用单字「图」；资产名「连招图」除外） |
| event graph | 事件图表 |
| node | 节点 |
| pin / port | 引脚 |
| exec pin / exec | 执行引脚 / 执行 |
| wire / wired / unwired | 连线 / 已连线 / 未连线 |
| option (node option) | 选项 |
| function | 函数 |
| property | 属性 |
| variable | 变量 |
| struct | 结构体（不用「结构」） |
| member (script member) | 成员 |
| target | 目标 |
| self / owner | 自身 / 拥有者 |
| event | 事件 |
| latent (node) | 延迟（节点） |
| pure | 纯（节点） |
| editor | 编辑器 |
| inspector | 检视面板 |
| hierarchy | 层级 |
| viewport / preview | 视口 / 预览 |
| gizmo | 控制柄 |
| toolbar | 工具栏 |
| asset browser / resource browser | 资源浏览器 |
| library (node library) | 节点库 |
| category | 分类（不用「类别」） |
| default | 默认 |
| enabled / disabled | 启用 / 禁用（不用「停用」） |
| tick | **tick（不译）**；"per tick" = 每 tick，"next tick" = 下一个 tick（用户 2026-11-14：「我觉得就是英文的 tick 比较好，不要是所有的东西都必须用中文来表示」） |
| frame | 帧 |
| second(s) | 秒 |
| block (Minecraft) | 方块（距离单位也是"格"：`1.5 blocks` = 1.5 格） |
| item | 物品 |
| player | 玩家 |
| mob | 生物 |
| world / level | 世界（不用「关卡」：level 的坐标系 = 世界坐标系，level 的物理 = 世界物理） |
| dimension | 维度 |
| vanilla | 原版 |
| mod | 模组 |
| server / client | 服务端 / 客户端（不用「服务器」） |
| authority | 权威端 |
| owner (network) / owning client | 拥有者 / 拥有者客户端 |
| simulated proxy | 模拟代理 |
| replicate / replication | 复制 |
| predict / prediction | 预测 |
| correction | 纠正 |
| RPC / multicast | RPC / 多播 |
| debug / debugger | 调试 / 调试器 |

## 动画

| English | 中文 |
|---|---|
| animation | 动画 |
| animation clip / clip | 动画片段 / 片段 |
| skeleton | 骨架 |
| bone / joint | 骨骼 / 关节（不用「骨头」） |
| root (bone) | 根骨骼 |
| socket | 插槽 |
| mesh | 网格体（Unreal 的 skeletal mesh = 骨骼网格体；导航网格、混合空间的网格不在此列） |
| skinned mesh | 蒙皮网格体 |
| material / shader / texture | 材质 / 着色器 / 纹理 |
| renderer | 渲染器 |
| custom primitive data（渲染器自己的、材质参数能读的那组数，doc 77 §9） | 自定义图元数据 |
| animation blueprint (ABP) | 动画蓝图 |
| anim graph | 动画图表 |
| state machine / state / transition | 状态机 / 状态 / 过渡 |
| state tree（StateTree，doc 52）/ its state / transition / run status / scheduled tick | 状态树 / 状态 / 过渡 / 运行状态 / 计划 tick |
| transition rule | 过渡规则 |
| entry (state machine) | 入口 |
| blend / blend space / blend profile | 混合 / 混合空间 / 混合配置 |
| blend time / blend in / blend out | 混合时间 / 混入 / 混出 |
| pose | 姿势 |
| sequence player | 序列播放器 |
| additive | 叠加 |
| aim offset | 瞄准偏移 |
| root motion | 根运动 |
| curve | 曲线 |
| layer / linked anim layer | 层 / 链接动画层 |
| montage | 蒙太奇 |
| montage section | 分段 |
| slot (montage) | 槽位 |
| notify / notify state | 通知 / 通知状态 |
| track | 轨道 |
| playhead / timeline | 播放头 / 时间轴 |
| play rate | 播放速率（不用「播放速度」） |
| loop | 循环 |
| morph target | 变形目标 |
| IK / two bone IK / foot placement | IK / 双骨骼 IK / 脚部放置 |
| motion warping / warp target | 运动扭曲 / 扭曲目标 |
| anim dynamics (physics bones) | 动画动力学 |
| update rate optimization (URO) | 更新频率优化（URO） |
| Animation（节点库文件夹 `es_anim`）/ Animation Library / Math Library | 动画 / 动画库 / 数学库 |
| Animation Blueprint Run（类名） | 动画蓝图运行 |
| curve name | 曲线名称 |
| Deg Sin / Cos / Tan / Asin / Acos / Atan / Atan 2 | Sin（度）… Atan2（度）（三角函数名不译，同旧 `es_sin`、KG `math_atan2`） |
| Normalize Axis / Clamp Axis | 归一化轴 / 钳制轴（按本项目 normalize = 归一化、clamp = 钳制；关键词里留「角度回绕」） |
| strafe | 横移 |
| inertialization | 惯性化 |
| dead blending | Dead Blending（节点名不译，同一句里再提也写原名） |
| extrapolation / half life | 外推 / 半衰期 |
| filtered bones / filtered curves / extrapolation filtered curves | 不参与的骨骼 / 不参与的曲线 / 不外推的曲线 |
| mesh space / root space | 网格体空间 / 根空间 |

## 移动（Mover）

| English | 中文 |
|---|---|
| mover / movement component | Mover / 移动组件 |
| movement mode | 移动模式 |
| walking / falling / flying / swimming | 行走 / 下落 / 飞行 / 游泳 |
| sprint / crouch (sneak) / prone / jump | 疾跑 / 潜行 / 匍匐 / 跳跃 |
| layered move | 分层移动 |
| instant move effect | 即时移动效果 |
| intent / move input | 意图 / 移动输入 |
| velocity / speed / acceleration | 速度 / 速度 / 加速度（UE 中文两个都叫速度：Max Walk Speed = 最大行走速度）；rate 才是"速率"（play rate = 播放速率） |
| gravity / up direction | 重力 / 上方向 |
| orientation / facing / yaw / pitch / roll | 朝向 / 面向 / 偏航 / 俯仰 / 翻滚 |
| mount / rider / vehicle | 骑乘 / 骑手 / 载具 |
| controller / player controller | 控制器 / 玩家控制器 |
| control rotation | 控制旋转 |
| camera / spring arm | 摄像机 / 弹簧臂（不用「相机」） |
| Jump Upwards Speed（检视面板的 Jump Speed 是同一属性） | 跳跃向上速度 |
| Character Movement Component | 角色移动组件（UE 官方） |
| Owning Movement（ABP 里未连线的 Target） | 所属 Mover |
| ground speed / ground normal | 地面速度 / 地面法线（Get Velocity 已占「获取速度」） |
| Is Grounded / Is On Ground / Is Airborne | 是否着地（脚的接触）/ 是否在地面上（模式）/ 是否在空中（模式） |
| Get Last Input Vector | 获取最后输入向量（UE `GetLastInputVector`） |
| Get Actor Yaw / Pitch / Roll | 获取 Actor 偏航 / 俯仰 / 翻滚（Actor 不译；「身体偏航」留在关键词） |
| Body Shape Component / body size / width / height | 身体形状组件 / 身体尺寸 / 宽度 / 高度 |
| box（实体的碰撞盒） | 碰撞箱 |
| stance | 姿态（= `Stance` enum、`StanceSettings`） |
| Step Height / Eye Height | 台阶高度 / 眼睛高度（检视面板字段名；UE 的最大步高、基础眼高度在关键词） |
| Scaled X | 缩放后的X |
| Collision Profile Name | 碰撞预设名称 |

## 控制绑定（Control Rig，doc 70）

| English | 中文 |
|---|---|
| Control Rig / rig | 控制绑定 / 绑定（节点、资产类型、检视面板同一个词；不用「控制装配」「骨骼绑定」） |
| control（rig 里给人拖的那个元素） | 控制器 |
| null / bone / curve（rig 的元素） | 空节点 / 骨骼 / 曲线 |
| variable（rig 的输入 / 输出变量） | 变量；number variable = 数值变量 |
| Forwards Solve / Backwards Solve / Construction | 正向求解 / 反向求解 / 构造 |
| event queue | 事件队列 |
| initial transform / initial pose | 初始变换 / 初始姿势 |

## 物理（物理资产 / 约束 / 刚体）

检视面板字段和脚本成员（Set X / Get X / 引脚）同一个词；Rigid Body 节点和 Anim Dynamics 的同名字段也同一个词。

| English | 中文 |
|---|---|
| constraint drive / motor（UE 的 Motor 也是它） | 驱动（不用「马达」）：angular drive = 角驱动，linear drive = 线性驱动，position / velocity drive = 位置驱动 / 速度驱动，SLERP / twist / swing drive = SLERP 驱动 / 扭转驱动 / 摆动驱动；Angular Drive Mode = 角驱动模式；`SetAllMotors…` → 「设置所有角…驱动」 |
| angular / linear limits | 角度限位 / 线性限位 |
| linear / angular breakable, break threshold | 线性可断裂 / 角度可断裂，线性断裂阈值 / 角度断裂阈值 |
| projection（约束的 projection） | 投影纠正（投影纠正线性容差 / 角度容差 / 线性系数 / 角度系数） |
| disable collision（约束两端） | 禁用碰撞 |
| CCD（Use CCD / Allow CCD） | CCD 不译：使用 CCD / 允许 CCD |
| mass scale / gravity scale | 质量倍率 / 重力倍率 |
| override mass / Set Mass Override In Kg | 覆盖质量 / 设置覆盖质量（千克） |
| linear damping / angular damping | 线性阻尼 / 角阻尼 |
| Component Linear Acc / Vel Scale / Component Applied Linear Acc Clamp | 组件线性加速度缩放 / 组件线性速度缩放 / 组件施加线性加速度钳制 |
| cloth（布料资产、渲染器上的那一项） | 布料 |
| wind source（组件）；Directional / Point；Strength / Speed / Min·Max Gust Amount / Radius | 风源；定向 / 点；强度 / 速度 / 最小·最大阵风量 / 半径 |
| Enable Wind / Wind Scale（Anim Dynamics 的） | 启用风 / 风力缩放 |
| teleport（布料里的跳一下整个搬过去，和移动组件同一个词；用户 11-26 定统一） | 传送 |
| size bracket（更新频率优化按屏幕大小分的档，LOD 阈值比的那个） | 尺寸档位 |

## 输入

| English | 中文 |
|---|---|
| input action | 输入动作 |
| input mapping context | 输入映射上下文 |
| binding / key | 绑定 / 按键 |
| trigger (input) | 触发器 |
| modifier (input) | 修饰器 |
| dead zone | 死区 |
| hold / tap / pressed / released | 按住 / 轻按 / 按下 / 松开 |
| Time Held / Time Waited / Test Already Pressed / Test Already Released | 按住时间 / 等待时间 / 检测已按下 / 检测已松开 |

## 碰撞与命中

| English | 中文 |
|---|---|
| collider / collision | 碰撞体 / 碰撞 |
| body shape | 身体形状 |
| hit / hit result | 命中 / 命中结果 |
| overlap | 重叠 |
| trace / sweep | 追踪 / 扫掠 |
| channel / object type | 通道 / 对象类型 |
| attack volume / attack window | 攻击体积 / 攻击窗口 |
| projectile | 投射物 |
| knockback | 击退 |
| block (a hit, with a shield) / parry | 格挡 / 弹反 |

## GAS（Gameplay 技能系统）

| English | 中文 |
|---|---|
| ability / gameplay ability | 技能 / Gameplay 技能 |
| ability system component (ASC) | 技能系统组件（ASC） |
| gameplay effect (GE) | Gameplay 效果 / 效果 |
| attribute / attribute set | 属性 / 属性集 |
| gameplay tag / tag container / tag query | Gameplay 标签 / 标签容器 / 标签查询 |
| gameplay cue / cue tag / cue notify | Gameplay 提示 / 提示标签 / 提示通知（资产类型、节点名、字段、说明都用它，不用「表现提示」、`GameplayCue` 或英文 cue；同一句里再提可简称「提示」）；样式 Burst / Looping → 一次性 / 持续 |
| gameplay event / payload | Gameplay 事件 / 载荷 |
| modifier (GE) | 修饰器 |
| magnitude | 数值 |
| execution (calculation) | 执行计算 |
| duration / period / stack / stack count | 持续时间 / 周期 / 堆叠 / 堆叠层数（不用「叠层」） |
| cooldown / cost | 冷却 / 消耗 |
| spec / handle | 规格 / 句柄 |
| ability task | 技能任务 |
| activate / commit / cancel / end | 激活 / 提交 / 取消 / 结束 |
| targeting / target data | 瞄准 / 目标数据 |
| damage | 伤害 |
| apply (an effect) / applier / active (effect) | 应用 / 应用者、应用方 / 生效的（Active Handle = 生效句柄）；效果一律「应用」不用「施加」，「施加」只留给力、速度、倍率这类物理量 |
| asset tag / granted tag | 资产标签 / 授予标签 |
| inhibited / dormant / wake | 被抑制 / 被抑制 / 恢复 |
| immunity | 免疫 |
| instigator / source (of an effect) | 发起者 / 来源 |
| source object（Source Object，技能授予 / 效果上下文的） | 源对象 |
| removal info / premature removal / removal policy | 移除信息 / 提前移除 / 移除策略 |
| async task（任务节点上的 Async Task 引脚） | 异步任务 |
| Wait X（技能任务） | 等待X；`_Query` 版本 → 「（查询）」 |
| combo graph / combo move（doc 57，我们自己的） | 连招图 / 招式（资产名就叫「连招图」，不改成「图表」；连招节点上的 move 引脚是「招式」，Mover 的 move 才是「移动」） |

## AI 感知（doc 50 §6）

| English | 中文 |
|---|---|
| AI Perception / perception | AI 感知 / 感知 |
| sense（Sight / Hearing / Damage …） | 感官（视觉 / 听觉 / 伤害 …） |
| Senses Config / Dominant Sense | 感官配置 / 主导感官 |
| stimulus / stimuli source | 刺激 / 刺激源 |
| team / Team Id | 队伍 / 队伍 ID |
| affiliation；hostile / neutral / friendly | 阵营；敌对 / 中立 / 友好（字段 Detect Friendlies → 检测友方） |
| noise / loudness | 噪音 / 响度 |
| Max Age（刺激） | 最长记忆时间（结构体里的 Age → 年龄） |
| Sight Radius / Lose Sight Radius | 视线半径 / 失去视线半径 |
| Touch / Team / Prediction（感官） | 触碰 / 队伍 / 预测 |
| listener（感知的） | 监听者（不用「感知者」） |
| Successfully Sensed | 成功感知 |
| Pawn（UE 的） | Pawn（不译；正文里说「活的身体」） |
| sense asset（es_sense）/ Implementation | 感官资产（AI 感官）/ 实现 |
| broadcaster / last known location / information age | 发出者 / 最后已知位置 / 信息年龄 |

## 界面

| English | 中文 |
|---|---|
| world UI | 世界 UI |
| HUD | HUD |
| GUI layer（屏幕上原版的快捷栏、准星这类一层；NeoForge 的叫法） | GUI 层 |
| widget | 控件 |
| billboard | 广告牌 |
| VFX / particle / effect (visual) | 视觉特效 / 粒子 / 特效 |
| FX Asset / Play On Enable / Attached（FX 播放器；检视面板和成员同一个词） | 特效资产 / 启用时播放 / 附着 |
| Attached / Attach To（特效、Gameplay 提示、声音都一样） | 附着 / 附着到（不用「跟随」「附加」） |
| FX 的参数 slot（Set FX Float / Color） | 槽位（颜色槽位） |
