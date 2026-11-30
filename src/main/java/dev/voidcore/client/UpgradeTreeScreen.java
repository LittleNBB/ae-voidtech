package dev.voidcore.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.VoidCore;
import dev.voidcore.logic.CostEntry;
import dev.voidcore.menu.UpgradeTreeMenu;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradePlayerState;
import dev.voidcore.upgrade.client.ClientTreeState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 虚空升级终端的<b>升级树画布</b>（docs/design/TERMINAL_ARCHITECTURE.md §3；数据接口按
 * {@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §8）。
 *
 * <p>形态参考 FTB Quests 的树视图 + AE 终端的观感：可拖动、可缩放、可平移，
 * 视口外的内容一律裁掉。美术只做毛胚 —— 全部用 {@link GuiGraphics#fill} 画方块/线段/
 * 多边形，<b>零 PNG</b>，颜色只取自 {@link VoidPalette}（未新增任何色）。</p>
 *
 * <h2>§8 的三条硬约束（本类的实现方式）</h2>
 * <table border="1">
 *   <caption>硬约束与落点</caption>
 *   <tr><th>约束</th><th>本类怎么保证</th></tr>
 *   <tr><td>连线<b>只</b>从 {@code prerequisites} 来</td>
 *       <td>{@link #drawEdges} 唯一的数据源是 {@link UpgradeNode#allPrereqIds()}
 *           （= {@code all + any + groups}），<b>没有</b>任何按 {@code layer} 邻近或
 *           数组相邻补线的分支。前置 id 在布局里查不到就整条不画 ——
 *           宁可少一条线，也不画一条不存在的依赖。</td></tr>
 *   <tr><td>颜色<b>只</b>表达状态</td>
 *       <td>{@link #fillOf} / {@link #borderOf} 的入参只有 {@link NodeState}，
 *           函数体内<b>不出现</b> {@code category}、{@code kind}、{@code role} 作配色依据。
 *           {@code kind} 只决定<b>形状</b>与 {@code RULE} 的<b>尺寸</b>（§8.1「尺寸更大，不靠颜色」）。</td></tr>
 *   <tr><td>布局支持任意 DAG</td>
 *       <td>纵向 = {@code layer}，横向 = 同层内按 {@code id} 排序后居中排开；
 *           没有「三列」概念，分岔 / 汇合 / 断头都是同一个算法画出来的。</td></tr>
 * </table>
 *
 * <h2>坐标从哪来（⚠ 临时方案，等数据包补字段后替换）</h2>
 * <p>{@link UpgradeNode} 只有 {@code layer}，<b>没有</b> {@code lane} / {@code order}
 * （{@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §5.0 的 {@code layout} 三字段数据包尚未提供）。
 * 所以：</p>
 * <ul>
 *   <li><b>纵向</b>：{@code worldY = -layer * }{@value #LAYER_STEP}（层号越大越靠上，
 *       与 §1.0「所有连接只能向上、核心在最底部」一致）。</li>
 *   <li><b>横向</b>：同一层内按 {@code id} <b>字典序</b>排序，取第 {@code i} 个
 *       （共 {@code n} 个）→ {@code worldX = (i - (n-1)/2) * }{@value #LANE_STEP}。</li>
 * </ul>
 * <p><b>为什么按 id 排</b>：它是当前唯一稳定且与两端一致的排序键 ——
 * 服务端 {@code ServerUpgradeAccess.all()} 也按 id 排，于是「第几个节点」这个槽位号
 * 在客户端与服务端指的是同一个节点（等级槽 {@link UpgradeTreeMenu#levelOfSlot} 依赖它）。
 * <b>代价</b>：同层新增一个 id 靠前的节点，会让整层左右重排。这是临时方案的已知缺陷，
 * 不是 bug；数据包补上 {@code lane}/{@code order} 之后，本类只替换
 * {@link #buildLayout} 里算 {@code worldX} 的那一行即可，其余（连线、命中测试、裁剪）
 * 全部只看算出来的坐标，不需要动。</p>
 *
 * <h2>视图变换（可拖动 / 缩放 / 平移）</h2>
 * <pre>
 * screen = viewCenter + pan + world * zoom
 * zoom   ∈ [0.5, 2.0]，初始 1.0
 * </pre>
 * <table border="1">
 *   <caption>输入绑定</caption>
 *   <tr><th>输入</th><th>行为</th></tr>
 *   <tr><td>左键按住<b>空白处</b>拖动</td><td>平移（{@code pan += 鼠标增量}）</td></tr>
 *   <tr><td><b>滚轮</b></td><td><b>缩放</b>，以鼠标位置为中心（不是屏幕中心）：
 *       {@code pan = mouse - viewCenter - world * newZoom}，保证指针下的那个世界点不动</td></tr>
 *   <tr><td><b>Ctrl + 滚轮</b></td><td><b>上下滚动</b>（拖动之外的第二种平移）</td></tr>
 *   <tr><td><b>Shift + 滚轮</b></td><td>左右滚动</td></tr>
 *   <tr><td>左键<b>点节点</b></td><td>可购买 → 发 {@code UpgradeBuyRequestPayload}；
 *       其它状态 → 不发包，原因写在 tooltip 里（不静默失败）</td></tr>
 * </table>
 *
 * <p><b>为什么滚动用 Ctrl+滚轮而不是直接滚轮</b>：树视图里「滚轮 = 缩放」是 FTB / 地图类
 * 界面的肌肉记忆，改成滚动会让每一个想放大的人都先缩小一次。所以把平移放在修饰键上，
 * 两者都能做到，且不互相抢。</p>
 *
 * <h2>终端条件（探针在 {@link UpgradeTreeMenu}，本类不认识终端方块）</h2>
 * <ul>
 *   <li><b>终端未接入 ME 网络</b>（{@code DATA_TERMINAL_ONLINE == 0}）→ 视口中央显示
 *       「终端未接入网络」，<b>节点与连线全部不绘制</b>。</li>
 *   <li><b>核心未连接网络</b>（{@code DATA_CORE_ONLINE == 0}）→ 视口中央显示
 *       「核心未连接网络」，<b>节点与连线全部不绘制</b>（§任务 6 的硬要求）。</li>
 *   <li>两者都在线才画树。判定值来自
 *       {@code VoidUpgradeTerminalBlockEntity#isCoreOnline()}，经
 *       {@link UpgradeTreeMenu#liveData} 注入 —— 本类<b>零</b>对该 BE 类型的编译期依赖。</li>
 * </ul>
 *
 * <h2>状态判定（客户端近似，服务端才是权威）</h2>
 * <p>客户端对 {@code prerequisites} / {@code not} 做只读求值，用于上色与 tooltip；
 * 真正的「能不能买」由服务端 {@code UpgradeBuyRequestPayload} 处理器按当下快照重新判定。
 * 时代门禁用「已解锁的时代入口中最大的 era，没有入口时按 1」近似
 * （与 {@code UpgradePlayerState#era()} 的口径同源，但没有网络兜底时可能滞后）。
 * 因此本类的「可购买」是<b>提示</b>，不是授权 —— 点下去仍可能被服务端拒绝并回一条提示。</p>
 *
 * <p>本次<b>不</b>新增贴图、<b>不</b>引入 GUI 库、<b>不</b>改 {@code PowerCoreScreen} /
 * {@code PowerCoreMenu} / {@code UpgradeNode} / 网络协议。</p>
 */
public class UpgradeTreeScreen extends AbstractContainerScreen<UpgradeTreeMenu> {

    // ---- 面板几何（由窗口决定；AE 的 176 是「物品容器」的硬规格，树画布不是容器）------------

    /** 面板最小 / 最大宽高（超出就夹取，避免小窗口画到屏幕外）。 */
    private static final int MIN_W = 200;
    private static final int MIN_H = 160;
    private static final int MAX_W = 420;
    private static final int MAX_H = 300;
    /** 面板与窗口边缘的留白。 */
    private static final int WINDOW_MARGIN = 12;

    /** 头部（标题 + 在线状态）高度。 */
    private static final int HEADER_H = 16;
    /** 视口与面板边缘的内缩。 */
    private static final int VIEW_PAD = 4;
    /** 底部提示行占用的高度。 */
    private static final int FOOTER_H = 12;

    /**
     * 自动升级队列抽屉（AE 风格的底部面板）。
     *
     * <p><b>为什么是抽屉而不是右侧一栏</b>：面板宽度被
     * {@code clamp(width - 12, 200, 420)} 限死最多 420px，切两栏后树画布
     * 不足 200px，而树有 142 个节点需要横向展开。底部抽屉是同一个意图
     * 在真实空间里的可行形态（详见 {@link QueuePanel} 类注释）。</p>
     */
    private final QueuePanel queuePanel = new QueuePanel();

    // ---- 树空间度量（世界单位；乘 zoom 后才是像素）---------------------------------------

    /** 层间距：每层 44 个世界单位。层号越大越靠上（{@code worldY} 为负）。 */
    private static final double LAYER_STEP = 44.0D;
    /** 同层间距：每个节点 40 个世界单位。 */
    private static final double LANE_STEP = 40.0D;
    /** 普通节点半径（世界单位）。 */
    private static final double NODE_RADIUS = 9.0D;
    /** {@code Kind.RULE} 的半径：§8.1「重要突破 → 尺寸更大，不靠颜色」。 */
    private static final double RULE_RADIUS = 13.0D;

    // ---- 缩放 ---------------------------------------------------------------------------

    /**
     * 缩放下限 —— <b>自动适配与手动滚轮共用同一个值</b>。
     *
     * <h2>为什么必须共用一个常量（曾经是两个，后果是「一滚就跳」）</h2>
     * <p>早期有两个常量：手动 {@code MIN_ZOOM = 0.5}、自动适配 {@code FIT_MIN_ZOOM = 0.12}。
     * 于是打开界面时 {@code centerOnTree} 把 143 节点的树压到 0.34x 才装得下，
     * 但玩家一滚轮，{@link #zoomAt} 把它夹到 {@code ≥ 0.5} —— <b>视图瞬间放大 47%</b>，
     * 而且再也缩不回 0.34（滚轮下限就是 0.5）。玩家看到的是「进来看 0.34，
     * 滚一下就变 0.50 且回不去了」。</p>
     *
     * <p>根因不是滚轮写错了，而是<b>「视图当前所处的缩放」必须永远落在「滚轮能到达的区间」内</b>
     * —— 这是任何缩放控件的不变量。自动适配是<b>设置</b>缩放的另一条写入路径，
     * 它写了滚轮区间外的值，就等于制造了一个滚轮无法复现也无法回归的状态。
     * 两条写入路径共用一个下限，不变量就恒成立。</p>
     *
     * <p>下限放到 0.12 而不是 0.5：整棵 143 节点的树要一屏看全，0.5 装不下。
     * 也不能无限低 —— 节点上的字在 0.1x 时无法辨认。这个值是
     * 「概览可行」与「文字可辨」的折中。</p>
     */
    private static final float MIN_ZOOM = 0.12F;
    private static final float MAX_ZOOM = 2.0F;

    /** 自动适配时四周留白（像素）。 */
    private static final double FIT_MARGIN = 12.0D;
    /** 每格滚轮的缩放系数。 */
    private static final float ZOOM_STEP = 1.1F;
    /** Ctrl / Shift + 滚轮 的滚动步长（像素）。 */
    private static final double SCROLL_STEP = 24.0D;

    /** 左键的 button 值（{@code GLFW.GLFW_MOUSE_BUTTON_LEFT}；不引 GLFW 常量以免多一个依赖面）。 */
    private static final int MOUSE_LEFT = 0;

    /** 右键：点节点 = 加入自动升级队列（见 {@code tryQueue}）。 */
    private static final int MOUSE_RIGHT = 1;

    /** 当前缩放；0.5 ~ 2.0。 */
    private float zoom = 1.0F;

    /** 平移（屏幕像素，相对视口中心）。 */
    private double panX;
    private double panY;

    /**
     * 拖动状态：按住左键在空白处平移。
     *
     * <p>字段名刻意<b>不叫</b> {@code dragging}：{@code AbstractContainerScreen} 有一个同名的
     * {@code protected boolean dragging}（原版用来做「按住左键拖过多个槽位分裂物品」）。
     * 同名会遮蔽父类字段 —— 编译能过，但父类方法读到的永远是父类那份，
     * 于是「我在画布上拖了一下，界面却开始分裂槽位物品」这类问题会非常难查。</p>
     */
    private boolean panning;
    private double lastDragX;
    private double lastDragY;

    // ---- 布局缓存 -------------------------------------------------------------------------

    /**
     * 布局结果：节点 → 世界坐标 + 半径 + 等级槽位号。
     *
     * @param slot 该节点在「按 id 排序的节点表」里的下标，用于
     *             {@link UpgradeTreeMenu#levelOfSlot(int)} 读等级
     */
    private record NodeView(UpgradeNode node, double worldX, double worldY,
                            double radius, int slot) {
    }

    /** 当前布局（{@code id → 视图}），{@link #syncLayout()} 重建。 */
    private Map<String, NodeView> layout = Map.of();
    /** 布局的绘制顺序（按 layer 升序、同层按 id），保证下层先画、上层压在上面。 */
    private List<NodeView> drawOrder = List.of();
    /** 世界坐标包围盒，用于首次居中与「树为空」判定。 */
    private double boundsMinX;
    private double boundsMaxX;
    private double boundsMinY;
    private double boundsMaxY;
    /** 上次构建布局时的 {@link ClientTreeState#changeVersion()}；-1 = 还没建过。 */
    private int observedChangeVersion = -1;
    /** 布局是否已经建过（空快照也要建一次，否则每帧都会重排）。 */
    private boolean layoutBuilt;
    /** 首次布局是否已经居中到视口（避免每帧重置玩家拖过的位置）。 */
    private boolean centered;

    /**
     * 本帧要用的布局指纹（见 {@link dev.voidcore.upgrade.layout.TreeLayoutCache#key}）。
     *
     * <p>{@code null} = 还没投影过任何快照。它同时充当
     * 「我正在等哪个指纹的布局结果」的凭据：{@link #syncLayout()} 拿着一份
     * 指纹去 {@code peek}，指纹对不上就是「还没算好」，而不是「算错了」。</p>
     */
    @Nullable
    private String layoutKey;

    /**
     * 上一次投影时用的规格表（与 {@link #layoutKey} 配套）。
     *
     * <p>必须留着：后台线程可能这一帧还没算完，下一帧要再次
     * {@code request} 同一个指纹，就得把<b>同一份</b>输入再交出去。</p>
     */
    private List<dev.voidcore.upgrade.layout.TreeLayout.NodeSpec> layoutSpecs = List.of();

    /**
     * 本帧悬停的节点（{@code null} = 没有）。
     *
     * <p>Phase 5 新增：{@link #drawHoverEdges} 要用它画跨层前置的虚线，
     * {@link #render} 里的 tooltip 也要用它。<b>每帧只算一次</b>，
     * 不要在各处重复调 {@code nodeAt}。</p>
     */
    @Nullable
    private NodeView hovered;

    public UpgradeTreeScreen(UpgradeTreeMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = MIN_W;
        this.imageHeight = MIN_H;
    }

    // ---- 生命周期 -------------------------------------------------------------------------

    /**
     * 面板尺寸按窗口计算：树要尽量大的画布，但绝不超出窗口（小窗口下夹到最小值，
     * 此时视口变小、树照常可拖动查看）。
     *
     * <p>必须在 {@code super.init()} <b>之前</b>写 {@code imageWidth/imageHeight}：
     * {@code AbstractContainerScreen.init()} 用它们算 {@code leftPos/topPos}，
     * 赋晚了就会出现「面板按新尺寸画、但整体位置还是按旧尺寸居中」的错位。</p>
     */
    @Override
    protected void init() {
        this.imageWidth = Mth.clamp(this.width - WINDOW_MARGIN, MIN_W, MAX_W);
        this.imageHeight = Mth.clamp(this.height - WINDOW_MARGIN, MIN_H, MAX_H);
        super.init();
        // 投影同步做，求解丢后台（见 syncLayout 的注释）。首次打开时
        // layout 为空 → 这一帧显示「布局中…」，下一次 render 命中后自动接上。
        this.syncLayout();
        this.centerOnTree();
    }

    // ---- 布局（⚠ 临时：layer 分层 + 同层 id 排序）-----------------------------------------

    /**
     * 把快照投影成布局输入，并<b>尽力</b>拿到对应的坐标。
     *
     * <h2>为什么分成「投影」与「求解」两段</h2>
     * <p>投影（{@link UpgradeNode} → {@link dev.voidcore.upgrade.layout.TreeLayout.NodeSpec}）
     * 是百来次字段读取，微秒级，随便同步做；求解要跑模拟退火，<b>约 650 ms</b>。</p>
     *
     * <p>早期两段合在一起、每帧同步跑，于是 {@code init()} 里卡三秒多（见
     * {@link dev.voidcore.upgrade.layout.TreeLayoutCache} 的类注释）。现在：</p>
     * <ol>
     *   <li>投影永远同步做完 —— 它便宜，而且是「这棵树长什么样」的唯一真相；</li>
     *   <li>用投影结果算指纹，去 {@link dev.voidcore.upgrade.layout.TreeLayoutCache} 取；</li>
     *   <li><b>没取到就请求后台算，然后本帧直接返回</b>（{@code layout} 保持上一份 /
     *       为空）。下一帧再取，直到命中。</li>
     * </ol>
     *
     * <p>取不到时不阻塞等待是<b>刻意的</b>：阻塞就等于把 650 ms 从后台搬回渲染线程，
     * 一个字都没省。界面这几帧显示「布局中…」（见 {@link #blockedMessage}），
     * 这比画面冻住但什么都不显示要诚实。</p>
     *
     * <h2>为什么不再用「同层按 id 字典序居中」</h2>
     * <p>那个临时方案有两个致命后果：横向位置与拓扑无关，于是
     * <b>连线必然斜穿整个画面</b>；而且每层都居中，视觉上永远是个纺锤形，
     * 左右大片空间浪费。新算法用分层 DAG 的重心法 + 保序回归，
     * 让横坐标反映「谁是谁的孩子」。</p>
     *
     * <p><b>不承诺绝对零交叉</b>（那是 NP-hard）：优先级是
     * 节点不重叠 &gt; 分支可读 &gt; 交叉尽量少。布局确定性由 id 兜底保证。</p>
     */
    private void syncLayout() {
        int version = ClientTreeState.changeVersion();
        if (this.layoutBuilt && version == this.observedChangeVersion) {
            return;
        }
        this.observedChangeVersion = version;
        this.layoutBuilt = true;

        // ---- 1. 投影（便宜，同步做）------------------------------------------------
        List<UpgradeNode> nodes = ClientTreeState.snapshot().nodes();
        List<UpgradeNode> sortedById = new ArrayList<>(nodes);
        sortedById.sort(Comparator.comparing(UpgradeNode::id));

        List<dev.voidcore.upgrade.layout.TreeLayout.NodeSpec> specs =
                new ArrayList<>(sortedById.size());
        for (UpgradeNode node : sortedById) {
            specs.add(new dev.voidcore.upgrade.layout.TreeLayout.NodeSpec(
                    node.id(), node.layer(), node.allPrereqIds(),
                    node.kind() == UpgradeNode.Kind.RULE ? RULE_RADIUS : NODE_RADIUS));
        }
        this.layoutSpecs = List.copyOf(specs);
        this.layoutNodes = List.copyOf(sortedById);
        this.layoutKey = dev.voidcore.upgrade.layout.TreeLayoutCache.key(
                this.layoutSpecs, LAYER_STEP, LANE_STEP);

        // ---- 2. 求解（昂贵；命中缓存就用，否则请求后台）----------------------------
        applyLayoutIfReady();
    }

    /**
     * 缓存命中就把坐标拷进 {@link #layout}，否则请求后台计算。
     *
     * <p>{@code init()} 与每帧 {@link #render} 都会调它（后者负责「等后台算好」）。</p>
     *
     * <p><b>不持有任何一次性状态</b>：它每次都从 {@link #layoutKey} / {@link #layoutSpecs}
     * 重新判断，所以「上一帧请求了但没算完」「算完了但还没装」「数据又变了导致指纹换代」
     * 这几种情形都自然收敛，不需要额外的状态位。</p>
     */
    private void applyLayoutIfReady() {
        if (this.layoutKey == null) {
            return;
        }
        dev.voidcore.upgrade.layout.TreeLayout.Result res =
                dev.voidcore.upgrade.layout.TreeLayoutCache.peek(this.layoutKey);
        if (res == null) {
            // 还没算好：请求（已在算则内部直接返回），本帧继续画旧布局 / 加载提示。
            dev.voidcore.upgrade.layout.TreeLayoutCache.request(
                    this.layoutKey, this.layoutSpecs, LAYER_STEP, LANE_STEP);
            return;
        }
        // 同一份结果重复拷没有意义。用结果对象身份比对：缓存只留最近一份，
        // 且每次重算都产生新对象，所以引用相同 ⟺ 内容相同，不会误判。
        if (this.appliedResult == res) {
            return;
        }
        this.appliedResult = res;

        // 槽位号 = 按 id 排序后的下标（与 ServerUpgradeAccess.all() 同一规则）。
        // ⚠ 槽位号与「布局位置」是两件事：槽位号决定等级同步的下标，布局只决定坐标。
        List<UpgradeNode> sortedById = this.layoutNodes;
        Map<String, Integer> slotById = new LinkedHashMap<>();
        for (int i = 0; i < sortedById.size(); i++) {
            slotById.put(sortedById.get(i).id(), i);
        }

        Map<String, NodeView> views = new LinkedHashMap<>();
        List<NodeView> order = new ArrayList<>(sortedById.size());
        for (dev.voidcore.upgrade.layout.TreeLayout.Pos p : res.drawOrder()) {
            int slot = slotById.getOrDefault(p.id(), 0);
            NodeView view = new NodeView(
                    byId(sortedById, p.id()), p.x(), p.y(), p.radius(), slot);
            views.put(p.id(), view);
            order.add(view);
        }

        this.layout = views;
        this.drawOrder = List.copyOf(order);
        this.boundsMinX = res.minX();
        this.boundsMaxX = res.maxX();
        this.boundsMinY = res.minY();
        this.boundsMaxY = res.maxY();
        // 换了布局就要重新框一次视口（否则新树可能整个在视野外）。
        this.centered = false;
    }

    /** 已经装进 {@link #layout} 的那份结果（对象身份比对用；见 {@link #applyLayoutIfReady}）。 */
    @Nullable
    private dev.voidcore.upgrade.layout.TreeLayout.Result appliedResult;

    /**
     * 与 {@link #layoutKey} 同源的那份按 id 排序的节点表。
     *
     * <p>装布局时要用它算槽位号、按 id 反查 {@link UpgradeNode}，而那时
     * {@code ClientTreeState} 的快照<b>可能已经被换掉了</b>（后台算完是异步的，
     * 期间还收到同步包完全正常）。所以把当时那份节点表留着 ——
     * 布局的坐标与它是配套的，用新快照的节点去配旧坐标会得到「节点顺序错乱」。</p>
     */
    private List<UpgradeNode> layoutNodes = List.of();

    /** 按 id 找节点（布局回填时用；节点数上百，建一次索引比线性查找划算）。 */
    private static UpgradeNode byId(List<UpgradeNode> sorted, String id) {
        for (UpgradeNode n : sorted) {
            if (n.id().equals(id)) {
                return n;
            }
        }
        throw new IllegalStateException("布局返回了不存在的节点：" + id);
    }

    /**
     * 把整棵树框进视口：<b>先算适配缩放，再居中</b>（只在首次布局 / 重建后调用，
     * 不覆盖玩家后来拖过的位置与缩放过的手感）。
     *
     * <h2>Phase 5：从「固定 0.5 下限 + 人工拖动」改成「自动适配」</h2>
     * <p>节点从 9 个涨到 143 个之后，固定下限根本框不下整棵树 ——
     * 玩家最小只能缩到那个下限，还是看不全。现在的做法：
     * {@code zoom = min((W-2m)/treeW, (H-2m)/treeH)}，再夹到
     * {@code [MIN_ZOOM, MAX_ZOOM]}（与滚轮同一个下限，见 {@link #MIN_ZOOM}）。</p>
     *
     * <p><b>为什么还要有下限</b>（用户裁决）：一屏看全是<b>概览能力</b>，
     * 不代表概览时每个节点都必须清晰可读。若树极端宽高比导致缩放要低于下限，
     * 就停在下限、让玩家自己平移 —— 而不是把文字缩到不可辨认。</p>
     */
    private void centerOnTree() {
        if (this.centered || this.layout.isEmpty()) {
            return;
        }
        // 先按包围盒算「刚好铺满视口」的缩放。
        float fit = dev.voidcore.upgrade.layout.TreeLayout.fitZoom(
                new dev.voidcore.upgrade.layout.TreeLayout.Result(
                        Map.of(), List.of(),
                        this.boundsMinX, this.boundsMaxX, this.boundsMinY, this.boundsMaxY),
                viewRight() - viewLeft(), viewBottom() - viewTop(),
                FIT_MARGIN, MIN_ZOOM, MAX_ZOOM);
        this.zoom = fit;

        double worldCenterX = (this.boundsMinX + this.boundsMaxX) / 2.0D;
        double worldCenterY = (this.boundsMinY + this.boundsMaxY) / 2.0D;
        this.panX = -worldCenterX * this.zoom;
        this.panY = -worldCenterY * this.zoom;
        this.centered = true;
    }

    // ---- 视图变换 -------------------------------------------------------------------------

    private int viewLeft() {
        return this.leftPos + VIEW_PAD;
    }

    private int viewTop() {
        return this.topPos + HEADER_H;
    }

    private int viewRight() {
        return this.leftPos + this.imageWidth - VIEW_PAD;
    }

    private int viewBottom() {
        // 队列抽屉展开时，视口底必须上移 —— 否则树的节点会画到抽屉底下，
        // 而那看起来像「节点被面板切掉」而不是「面板占了空间」。
        //
        // 折叠时只让出 TITLE_H：标题栏始终可见，玩家才知道队列功能存在。
        return this.topPos + this.imageHeight - FOOTER_H - queueDrawerHeight();
    }

    /**
     * 队列抽屉的实际高度。
     *
     * <p><b>为什么夹到面板高度的一半</b>：面板最低 160px。若队列有 4 项，
     * 抽屉要 12 + 4×22 + 10 = 110px，视口只剩 50px —— 树实际上看不见了。
     * 而玩家的直觉是「我展开了队列，树被压扁」，不是「树消失了」。
     * 夹取后抽屉可能少显示几行，{@code visibleRows} 会一致地处理。</p>
     *
     * <p><b>所有调用点必须用这个方法</b>（渲染 / 命中 / 视口收缩）：
     * 三处各算一遍必然在某次改动后错位，而错位的表现是「点到了不对的行」。</p>
     */
    private int queueDrawerHeight() {
        int max = Math.max(QueuePanel.TITLE_H, (this.imageHeight - HEADER_H - FOOTER_H) / 2);
        return queuePanel.height(queueSize(), max);
    }

    /** 队列项数（供抽屉计算高度）。 */
    private int queueSize() {
        var snapshot = dev.voidcore.upgrade.client.ClientQueueState.snapshot();
        return snapshot.items().size();
    }

    private double viewCenterX() {
        return (viewLeft() + viewRight()) / 2.0D;
    }

    private double viewCenterY() {
        return (viewTop() + viewBottom()) / 2.0D;
    }

    /** 世界 → 屏幕 X。 */
    private double toScreenX(double worldX) {
        return viewCenterX() + this.panX + worldX * this.zoom;
    }

    /** 世界 → 屏幕 Y。 */
    private double toScreenY(double worldY) {
        return viewCenterY() + this.panY + worldY * this.zoom;
    }

    /** 屏幕 → 世界 X（缩放中心计算与命中测试都用它）。 */
    private double toWorldX(double screenX) {
        return (screenX - viewCenterX() - this.panX) / this.zoom;
    }

    private double toWorldY(double screenY) {
        return (screenY - viewCenterY() - this.panY) / this.zoom;
    }

    private boolean inViewport(double mouseX, double mouseY) {
        return mouseX >= viewLeft() && mouseX < viewRight()
                && mouseY >= viewTop() && mouseY < viewBottom();
    }

    /**
     * 以鼠标位置为中心缩放（不是以屏幕中心）。
     *
     * <p>算法：先把指针位置换算成世界坐标 {@code w}，缩放后反解平移量，使
     * {@code toScreen(w)} 仍等于原指针位置。若直接改 zoom 不动 pan，视图会朝左上角
     * 「跑掉」，放大时想看的那个节点会移出视口 —— 这是缩放交互最常见的手感缺陷。</p>
     */
    private void zoomAt(double mouseX, double mouseY, float factor) {
        float newZoom = Mth.clamp(this.zoom * factor, MIN_ZOOM, MAX_ZOOM);
        if (newZoom == this.zoom) {
            return;
        }
        double worldX = toWorldX(mouseX);
        double worldY = toWorldY(mouseY);
        this.zoom = newZoom;
        this.panX = mouseX - viewCenterX() - worldX * this.zoom;
        this.panY = mouseY - viewCenterY() - worldY * this.zoom;
    }

    // ---- 交互 -----------------------------------------------------------------------------

    /**
     * 左键：点节点 → 购买；点空白 → 开始拖动。
     *
     * <p>「点节点」与「拖动」按<b>按下位置</b>区分（不是松开时）。这样在节点上按下、
     * 拖到别处松开不会误触发购买 —— 树视图里节点很密，误触购买的代价是玩家花钱。</p>
     */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // ⚠ 顺序很重要：必须先处理本类自己的命中，再交给 super。
        // 原版 AbstractContainerScreen.mouseClicked 在「点在 GUI 内」时**总是返回 true**
        // （它要处理槽位点击与焦点），先调 super 会把每一次节点点击都吃掉，
        // 表现为「树能显示、怎么点都不买」。

        // ---- ① 队列抽屉优先 ----
        //
        // 抽屉画在视口之下，而视口命中测试（inViewport）用的是缩小后的区域，
        // 所以两者不会重叠。但抽屉**内部**的按钮必须比父类的槽位逻辑更早拿到事件。
        if (button == MOUSE_LEFT) {
            var snapshot = dev.voidcore.upgrade.client.ClientQueueState.snapshot();
            int drawerH = queueDrawerHeight();
            int drawerTop = this.topPos + this.imageHeight - FOOTER_H - drawerH;
            var hit = queuePanel.hitAt(mouseX, mouseY, this.leftPos, drawerTop,
                    this.imageWidth, drawerH, snapshot.items());
            if (hit != null) {
                handleQueueHit(hit);
                return true;
            }
        }

        if (button == MOUSE_LEFT && this.treeVisible() && inViewport(mouseX, mouseY)) {
            NodeView hovered = nodeAt(mouseX, mouseY);
            if (hovered != null) {
                this.tryBuy(hovered.node());
                return true;
            }
            // 空白处按下 = 开始平移。同时把事件咽掉，避免原版拿它去做槽位拖拽
            // （本菜单零槽位，但父类仍会去更新 focused slot）。
            this.panning = true;
            this.lastDragX = mouseX;
            this.lastDragY = mouseY;
            return true;
        }

        // ---- ② 右键点节点 = 加入自动升级队列 ----
        //
        // 与左键「立即购买」并列的第二入口（用户裁决：两者必须独立）。
        // 为什么用右键而不是「左键点两次」或「Alt+左键」：
        //   · 左键连点会与既有购买路径冲突（双击本来就是常见误操作）；
        //   · 组合键在没有提示的情况下玩家发现不了；
        //   · 右键在「点节点」这个语境下是空的，不存在冲突。
        if (button == MOUSE_RIGHT && this.treeVisible() && inViewport(mouseX, mouseY)) {
            NodeView hovered = nodeAt(mouseX, mouseY);
            if (hovered != null) {
                this.tryQueue(hovered.node());
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * 处理队列抽屉里的点击。
     *
     * <h2>为什么只发包、不改本地状态（用户裁决：不做乐观更新）</h2>
     * <p>每一类操作都要等服务端确认：</p>
     * <ul>
     *   <li>「移出队列」可能被拒绝 —— 那一项正在合成时服务端只会标记待移除；</li>
     *   <li>「上移 / 下移」可能被拒绝 —— 已到边界或该项待移除；</li>
     *   <li>加入队列可能被拒绝 —— 节点已购买、已在队列。</li>
     * </ul>
     * <p>若客户端先改显示，服务端拒绝后玩家会看到一个从未发生的状态，
     * 而下一次同步包到达时它又跳回去 —— 那种「闪一下又变回来」比什么都不做更让人困惑。</p>
     *
     * <p>服务端在每次成功操作后都会重发同步包（{@code syncQueueToPlayer}），
     * 所以「发包 → 等回包 → 界面更新」的延迟是一次网络往返，玩家感知不到。</p>
     */
    private void handleQueueHit(QueuePanel.Hit hit) {
        var snapshot = dev.voidcore.upgrade.client.ClientTreeState.snapshot();
        int generation = snapshot == null ? 0 : snapshot.generation();

        switch (hit.kind()) {
            case TOGGLE -> {
                // 纯本地显示状态：不涉及任何权威数据，可以直接改。
                queuePanel.setExpanded(!queuePanel.expanded());
                // 展开后视口变小，树的居中基准变了 —— 重新框一次，
                // 否则玩家会看到树被「挤」到一边。
                this.centered = false;
                this.centerOnTree();
            }
            case REMOVE -> {
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                        new dev.voidcore.upgrade.net.QueueRemoveRequestPayload(
                                generation,
                                net.minecraft.resources.ResourceLocation
                                        .fromNamespaceAndPath(
                                                dev.voidcore.VoidCore.MODID, hit.nodeId())));
            }
            case RESUME -> {
                // 只发包，不在本地改显示。服务端可能因权限/核心失效而拒绝，
                // 那时面板上的 ⏸ 必须保持 —— 乐观更新会显示一个从未发生的状态。
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                        new dev.voidcore.upgrade.net.QueueAutoResumeRequestPayload(generation));
            }
            case MOVE_UP, MOVE_DOWN -> {
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                        new dev.voidcore.upgrade.net.QueueMoveRequestPayload(
                                generation,
                                net.minecraft.resources.ResourceLocation
                                        .fromNamespaceAndPath(
                                                dev.voidcore.VoidCore.MODID, hit.nodeId()),
                                hit.delta()));
            }
        }
    }

    /** 拖动：只认「在空白处按下的左键」，节点上按下不会平移。 */
    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX,
                               double dragY) {
        if (this.panning && button == MOUSE_LEFT) {
            this.panX += mouseX - this.lastDragX;
            this.panY += mouseY - this.lastDragY;
            this.lastDragX = mouseX;
            this.lastDragY = mouseY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == MOUSE_LEFT) {
            this.panning = false;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    /**
     * 滚轮：缩放（默认） / Ctrl+滚轮 上下滚动 / Shift+滚轮 左右滚动。
     *
     * <p>缩放只在指针位于视口内时生效：在面板头部或底部提示行上滚轮不该改变树的状态。</p>
     */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!this.treeVisible() || !inViewport(mouseX, mouseY)) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        if (scrollY == 0.0D) {
            return true;
        }
        if (hasControlDown()) {
            this.panY += scrollY * SCROLL_STEP;
            return true;
        }
        if (hasShiftDown()) {
            this.panX += scrollY * SCROLL_STEP;
            return true;
        }
        this.zoomAt(mouseX, mouseY, scrollY > 0.0D ? ZOOM_STEP : 1.0F / ZOOM_STEP);
        return true;
    }

    /** 命中测试：屏幕坐标 → 最近的节点（用世界半径算，缩放后判定圈也跟着缩放）。 */
    @Nullable
    private NodeView nodeAt(double mouseX, double mouseY) {
        NodeView best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (NodeView view : this.drawOrder) {
            double dx = mouseX - toScreenX(view.worldX());
            double dy = mouseY - toScreenY(view.worldY());
            double radius = view.radius() * this.zoom;
            if (dx * dx + dy * dy <= radius * radius) {
                double dist = dx * dx + dy * dy;
                if (dist < bestDist) {
                    bestDist = dist;
                    best = view;
                }
            }
        }
        return best;
    }

    /**
     * 点击节点：<b>只有</b> {@link NodeState#isBuyable()} 为真的状态才发包
     * （即 {@code PURCHASABLE} 与 {@code UNLOCKED} 两种 —— 后者表示「已买过但没满级」，
     * <b>同样可以继续升级</b>）。
     *
     * <p>「不可购买 → 无反应」但<b>不静默</b>：原因写在 tooltip 里（{@link #nodeTooltip}），
     * 玩家悬停就能读到「缺什么 / 时代未到 / 已被排除」。静默丢弃是错的 ——
     * 玩家会以为点击没被识别。</p>
     *
     * <p>包里的身份用 {@link ResourceLocation}（稳定）+ 当前 {@code generation} +
     * <b>本地看到的该节点等级</b>：服务端先比版本再按 id 查节点，最后交给核心重新验证并计价。
     * 本类<b>不做</b>本地扣料预测。</p>
     *
     * <p><b>为什么把 {@code levelOf(node)} 一起带上</b>：这是幂等闸门。同一帧内的双击、
     * 快速连点、或网络层重发，会把两条内容完全相同的合法包送到服务端，而服务端
     * {@code tryUpgrade} 没有「请求唯一性」概念 —— 两条都通过校验就是<b>连升两级、扣两份料</b>。
     * 带上「我以为现在是 N 级」后，服务端能识别出第二条请求基于过期状态并拒掉它。
     * 它不是安全机制（伪造数字也只能跳过这道闸门），真正的权威判定全在服务端。</p>
     */
    private void tryBuy(UpgradeNode node) {
        if (this.minecraft == null || this.minecraft.gameMode == null) {
            return;
        }
        NodeState state = stateOf(node);
        // ⚠ 必须用 isBuyable()，不能写 state == PURCHASABLE。
        // 后者会让「已解锁未满级」（UNLOCKED）的节点永远发不出包 ——
        // 那正是用户实测到的「点到 1 级之后就再也升不动」。见 NodeState 的类注释。
        if (!state.isBuyable()) {
            return;
        }
        int generation = ClientTreeState.snapshot().generation();
        // 等级取自菜单同步值（与服务端 CoreData 同口径：按 id 排序后的槽位号），
        // 不是本地猜的，也不是「上一帧缓存」—— 每帧都可能被服务端同步更新。
        int expectedLevel = levelOf(node);
        PacketDistributor.sendToServer(
                new dev.voidcore.upgrade.net.UpgradeBuyRequestPayload(
                        generation, toResourceLocation(node.id()), expectedLevel));
    }

    /**
     * 把节点<b>加入自动升级队列</b>（与「立即购买」是完全独立的操作）。
     *
     * <h2>为什么是独立方法而不是 {@link #tryBuy} 的一个分支</h2>
     * <p>用户裁决明确：「立即购买不应该悄悄变成入队」。所以本方法
     * <b>不读</b> {@code NodeState.isBuyable()}、<b>不发</b> {@code UpgradeBuyRequestPayload}、
     * <b>不判</b>「材料够不够」—— 「加进队列」这个请求的意义就是「我先排着，等材料到了自己买」，
     * 材料不够恰恰是它存在的理由。</p>
     *
     * <p>它与 {@code tryBuy} 共用同一个触发手势（左键点节点）是不可能的：
     * 那样玩家无法表达「我要哪一个」。所以入口分开 ——
     * <b>左键点节点 = 立即购买</b>（既有行为，未改），
     * <b>右键点节点 = 加入队列</b>（新增）。</p>
     *
     * <h2>不做乐观更新</h2>
     * <p>只发包。服务端可能拒绝（已购买 / 已在队列），那时界面不会有任何变化 ——
     * 而错误的乐观更新会让玩家看到一个从未存在的队列项。</p>
     */
    private void tryQueue(UpgradeNode node) {
        if (this.minecraft == null || this.minecraft.gameMode == null) {
            return;
        }
        // 已购买的节点不入队：服务端也会拒，但在这里挡掉能省一次往返，
        // 且玩家不会看到「点了没反应」（因为根本没有请求发出去）。
        //
        // ⚠ 用 MAXED 而不是「PURCHASED」：Phase 3 之后节点是一次可买，
        // 「买过」在客户端就表现为「已达上限」，枚举里没有独立的 PURCHASED 值。
        if (stateOf(node) == NodeState.MAXED) {
            return;
        }
        int generation = ClientTreeState.snapshot().generation();
        PacketDistributor.sendToServer(
                new dev.voidcore.upgrade.net.QueueAddRequestPayload(
                        generation, toResourceLocation(node.id())));
    }

    /**
     * 节点 id → {@link ResourceLocation}。
     *
     * <p>数据包节点 id 有两种写法：本命名空间的<b>裸名</b>（{@code "bandwidth"}，
     * 见 {@code UpgradeNodeLoader#idFromPath}）与带命名空间的
     * {@code "othermod:path"}。直接 {@code tryParse("bandwidth")} 会得到
     * {@code minecraft:bandwidth} —— 少一次判断就会把购买请求指向一个不存在的节点，
     * 服务端只会回「尚未解锁」，症状是「点什么都买不了」。</p>
     */
    private static ResourceLocation toResourceLocation(String id) {
        if (id != null && id.indexOf(':') >= 0) {
            ResourceLocation parsed = ResourceLocation.tryParse(id);
            if (parsed != null) {
                return parsed;
            }
        }
        return ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, id == null ? "" : id);
    }

    // ---- 状态判定 -------------------------------------------------------------------------

    /**
     * §8.1 的视觉状态（{@code RULE} 只改尺寸，不改颜色，所以不在这里单列）。
     *
     * <h2>⚠ {@code UNLOCKED} 不是「可以买」，但 {@code PURCHASABLE} 也不是「唯一能买的」</h2>
     * <p>这两个状态描述的是<b>同一种可购买资格</b>的两个不同外观：
     * 0 级时用 {@code PURCHASABLE}（边框高亮，提示「还没买过」），
     * 已买过但没满级时用 {@code UNLOCKED}（中亮填充，提示「已经有一点进度」）。
     * 判断「这次点击能不能发包」必须用 {@link #isBuyable}，<b>不能</b>只比
     * {@code == PURCHASABLE}。</p>
     *
     * <p><b>这里踩过一个真实的坑</b>（用户实测：「点击再升级无反应，始终是 1 级」）：
     * 原实现让 1 级直接返回 {@code UNLOCKED}，而 {@code tryBuy} 只认
     * {@code PURCHASABLE}，于是任何 {@code max_level > 1} 的节点买过一次就再也买不了 ——
     * 每次点击都在发包<b>之前</b>就 return 了，服务端连日志都不会有。
     * 表现是「点了没反应」，而不是任何错误提示，所以最难查。
     * 注释写在这里而不是只写在 {@code tryBuy} 里：状态枚举的定义本身就该说明
     * 「它不是购买资格的判据」。</p>
     *
     * <p><b>Phase 3 后这条坑的形态消失</b>：节点一次可买，没有「第二级」要买。
     * 但<b>同类静默失败</b>仍可能发生 —— 客户端以为「没买」而服务端「已买」时，
     * 请求会被幂等闸门拒掉且玩家看不到原因。所以「状态枚举不是购买判据」这条
     * 纪律仍然有效，不要因为「现在只有一次」就把 {@code isBuyable()} 的单一实现拆掉。</p>
     */
    private enum NodeState {
        /** 已满级：最亮填充。不能再买。 */
        MAXED,
        /**
         * 已解锁（≥1 级）但<b>未满级</b>：中亮填充。
         *
         * <p><b>可以继续购买</b> —— 见类注释。它与 {@link #PURCHASABLE} 的差别只是外观：
         * 前者表示「买过一些」，后者表示「一次都没买过」。</p>
         */
        UNLOCKED,
        /** 一次都还没买过、且条件齐全：边框高亮。可以购买。 */
        PURCHASABLE,
        /** 前置未满足：暗淡 + 锁。不能买。 */
        LOCKED,
        /** 不可达成（{@code not} 成立 / {@code enabled=false}）：最暗。不能买。 */
        UNREACHABLE;

        /**
         * 本次点击是否应发购买请求。
         *
         * <p>把这个判断收成方法，是为了让「哪些状态可买」只有<b>一处</b>定义。
         * 散在 {@code tryBuy} 里写 {@code state == PURCHASABLE}，就会重演
         * 「1 级之后再也不能升级」那个 bug —— 而且下一次加新状态时同样会漏。</p>
         */
        boolean isBuyable() {
            return this == PURCHASABLE || this == UNLOCKED;
        }
    }

    /**
     * 本帧缓存的时代近似值（{@code -1} = 本帧还没算）。
     *
     * <p>为什么按帧缓存：{@link #stateOf} 对每个节点都要问一次时代，而
     * {@link #approximateEra()} 本身要遍历全部节点 —— 不缓存就是每帧 O(n²) 的重复计算。
     * 等级来自菜单同步值、树的形状来自快照，两者都不是在「同一帧中途」变的，
     * 所以一帧一个值是安全的。</p>
     */
    private int frameEra = -1;

    /** 某节点的等级（按 id 排序后的槽位号取菜单同步值；0 表示还没买过）。 */
    private int levelOf(UpgradeNode node) {
        NodeView view = this.layout.get(node.id());
        return view == null ? 0 : this.menu.levelOfSlot(view.slot());
    }

    /**
     * 客户端近似的当前时代：已解锁的时代入口里最大的 {@code era}；没有入口时按 1。
     *
     * <p>与服务端 {@link dev.voidcore.upgrade.UpgradePlayerState#era()} 的口径同源
     * （「已解锁的最高时代入口的 era」），但没有网络兜底，所以<b>只用于上色</b>。
     * 真正的时代门禁在服务端判定器里（{@code UpgradeUnlockEvaluator} 第②层）。</p>
     */
    private int approximateEra() {
        if (this.frameEra >= 0) {
            return this.frameEra;
        }
        int era = 0;
        for (NodeView view : this.drawOrder) {
            if (view.node().isEraEntry() && levelOf(view.node()) >= 1) {
                era = Math.max(era, view.node().eraRank());
            }
        }
        // 没有任何已解锁入口时按时代Ⅰ：与 UpgradePlayerState#fresh() 的初值一致
        // （0 是「未初始化」，用它会让所有非 root 节点被画成锁定态）。
        this.frameEra = era == 0 ? UpgradePlayerState.FIRST_ERA : era;
        return this.frameEra;
    }

    /**
     * 判定节点的视觉状态。
     *
     * <p>顺序与 {@code UpgradeUnlockEvaluator} 保持一致：硬门禁（enabled）→ {@code not}
     * → 满级 → 已解锁 → 时代 → 前置。顺序错了会出现「一个被 {@code not} 排除的节点
     * 显示成可购买」这种自相矛盾的画面（判定器注释里同一条理由）。</p>
     */
    private NodeState stateOf(UpgradeNode node) {
        // ① enabled=false：占位 / 未启用。参与拓扑（所以要画、要能当连线端点），
        //    但永不参与购买 —— §5.0.4 明确它**不是**「已完成」，所以按最暗的不可达成态。
        if (!node.enabled()) {
            return NodeState.UNREACHABLE;
        }
        int level = levelOf(node);
        int max = 1;   // Phase 3：节点一次可买，上限恒为 1（max_level 已退役）
        // ② not 排除条件：第一版只表达「该节点已达 1 级」，成立即永久不可满足。
        if (notActive(node)) {
            return NodeState.UNREACHABLE;
        }
        if (level >= max) {
            return NodeState.MAXED;
        }
        // ③ 时代门禁必须在条件之前（判定器 §3.3）：否则「跨代但条件齐全」会被画成可买。
        //
        // 例外与判定器一致：**时代入口**是打开这道门的钥匙，不能被自己挡住
        // （era=2 的入口要求 era>=2，而 era 由「已解锁的最高入口」推出 → 死锁）。
        // 只豁免时代这一项：前置与 enabled 照常生效，入口不是免费通行证。
        if (!node.isEraEntry() && approximateEra() < node.eraRank()) {
            return NodeState.LOCKED;
        }
        // ④ 前置。**这一关对「已买过」的节点同样有效**：升级到 2 级、3 级仍要满足前置，
        //    否则「满足一次就永久满足」会让条件形同虚设。
        if (!prereqsSatisfied(node)) {
            return NodeState.LOCKED;
        }
        // ⑤ 到这里就是可买的。两个状态只是外观不同：
        //    0 级 = 从没买过（PURCHASABLE，边框高亮）；≥1 级未满 = 买过一些（UNLOCKED，中亮）。
        //
        //    ⚠ 原来这里写的是 `if (level >= 1) return UNLOCKED;` 出现在④**之前**，
        //    于是 1 级节点直接返回 UNLOCKED 并跳过前置判断；更致命的是 tryBuy 当时只认
        //    PURCHASABLE，导致任何 max_level > 1 的节点买过一级就再也买不了。
        //    现在的顺序（先判完所有门槛，最后才决定外观）才是对的。
        return level >= 1 ? NodeState.UNLOCKED : NodeState.PURCHASABLE;
    }

    /** {@code not} 条件是否成立（只按「引用节点 ≥ 1 级」判定，与判定器的 NOT_FORBIDDEN_LEVEL 同值）。 */
    private boolean notActive(UpgradeNode node) {
        for (String notId : node.notNodes()) {
            NodeView ref = this.layout.get(notId);
            if (ref != null && this.menu.levelOfSlot(ref.slot()) >= 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * 前置是否全部满足：走 {@link UpgradeNode#effectiveGroups()} 的 N-of-M 统一逻辑。
     *
     * <p>只有当该组 {@code satisfied >= minRequired} 时才通过；<b>空前置视为满足</b>
     * （{@code docs/design/PREREQUISITE_MODEL.md} §3.1：空前置只表示「没有门槛」，不等于已完成 ——
     * 这里判的是「能不能买」，所以空前置正是可买）。</p>
     */
    private boolean prereqsSatisfied(UpgradeNode node) {
        List<UpgradeNode.PrereqGroup> groups = node.effectiveGroups();
        if (!node.hasAnyPrereq() || groups.isEmpty()) {
            return true;
        }
        for (UpgradeNode.PrereqGroup group : groups) {
            int satisfied = 0;
            for (String candidate : group.nodes()) {
                NodeView ref = this.layout.get(candidate);
                if (ref != null && this.menu.levelOfSlot(ref.slot()) >= 1) {
                    satisfied++;
                }
            }
            if (satisfied < group.minRequired()) {
                return false;
            }
        }
        return true;
    }

    // ---- 配色（唯一依据 = 状态；§8.1）------------------------------------------------------

    /** 填充色。入参只有状态 —— 这里<b>不允许</b>出现 category / role / kind 作依据。 */
    private static int fillOf(NodeState state) {
        return switch (state) {
            case MAXED -> VoidPalette.WHITE;        // 最亮
            case UNLOCKED -> VoidPalette.HIGHLIGHT; // 中亮
            case PURCHASABLE -> VoidPalette.SLOT;   // 常规可用态
            case LOCKED -> VoidPalette.DISABLED;    // 暗淡（07:46 允许的禁用色）
            case UNREACHABLE -> VoidPalette.OUTLINE; // 最暗
        };
    }

    /**
     * 描边色：可购买时高亮（§8.1「边框高亮」），其余统一外描边色。
     *
     * <p>判定用 {@link NodeState#isBuyable()} 而不是 {@code == PURCHASABLE}：
     * {@code UNLOCKED}（已买过但没满级）同样能继续升级，边框不高亮的话
     * 玩家会把它当成「已经点完了」的节点，而它其实还能点 ——
     * 这与「点击不发包」是同一个 bug 的两半，只修一半等于没修。</p>
     */
    private static int borderOf(NodeState state, boolean breathe) {
        if (state.isBuyable()) {
            // 轻微呼吸：在 HIGHLIGHT / WHITE 两色之间硬切（不插值 —— 07 铁律禁止渐变）。
            return breathe ? VoidPalette.WHITE : VoidPalette.HIGHLIGHT;
        }
        return VoidPalette.OUTLINE;
    }

    /** 节点中心文字的颜色：浅底压深字、深底压浅字，只为可读性，不承载状态信息。 */
    private static int textOf(NodeState state) {
        return switch (state) {
            case MAXED, UNLOCKED, PURCHASABLE -> VoidPalette.OUTLINE;
            case LOCKED, UNREACHABLE -> VoidPalette.HIGHLIGHT;
        };
    }

    // ---- 绘制 -----------------------------------------------------------------------------

    /**
     * 背景层：AE 六步面板 → 头部状态 → 视口底 → 树（连线 + 节点）→ 底部提示。
     *
     * <p>绘制顺序不可换：面板先铺底（整块填充），视口底再压在面板上形成凹陷，
     * 树最后画。提示文字放最上层，否则会被视口底盖掉。</p>
     */
    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // 1) 面板：07:156-180 六步（右侧无阴影，别"修正"成对称）。
        VoidPalette.drawPanel(guiGraphics, x, y, this.imageWidth, this.imageHeight);

        // 2) 头部：左侧「终端 / 核心」两个在线指示灯，右侧缩放倍数。
        drawOnlineDot(guiGraphics, x + 6, y + 6, this.menu.isTerminalOnline());
        drawOnlineDot(guiGraphics, x + 14, y + 6, this.menu.isCoreOnline());
        String zoomText = String.format(Locale.ROOT, "%.2fx", this.zoom);
        guiGraphics.drawString(this.font, zoomText,
                x + this.imageWidth - 6 - this.font.width(zoomText), y + 5,
                VoidPalette.SHADOW, false);

        // 3) 视口底：深度凹陷用 DISABLED（07:46「仅禁用态/深度凹陷」）。它同时让
        //    亮色节点有对比度 —— 树画布是「内容区」而不是容器面板。
        guiGraphics.fill(viewLeft(), viewTop(), viewRight(), viewBottom(), VoidPalette.DISABLED);

        // 4) 树本体：先在视口里裁剪，再画连线与节点。裁剪必须覆盖整段绘制，
        //    否则拖动到边缘时节点会画到面板外面（那是最刺眼的一类视觉 bug）。
        if (!this.treeVisible()) {
            drawCenteredNotice(guiGraphics, blockedMessage());
        } else {
            guiGraphics.enableScissor(viewLeft(), viewTop(), viewRight(), viewBottom());
            try {
                drawEdges(guiGraphics);
                // Phase 5：悬停时用虚线补出被隐藏的跨层前置关系（画在相邻边之上、节点之下）。
                drawHoverEdges(guiGraphics);
                drawNodes(guiGraphics);
            } finally {
                // 必须配对关闭：异常路径下没关掉会让后续整屏都被裁剪。
                guiGraphics.disableScissor();
            }
        }

        // 5) 自动升级队列抽屉。画在树之上、底部提示之前 ——
        //    它是「覆盖在视口下部的独立面板」，而不是视口内容的一部分。
        var queueSnapshot = dev.voidcore.upgrade.client.ClientQueueState.snapshot();
        int drawerH = queueDrawerHeight();
        int drawerTop = this.topPos + this.imageHeight - FOOTER_H - drawerH;
        queuePanel.render(guiGraphics, this.font,
                x, drawerTop, this.imageWidth, drawerH,
                queueSnapshot.items(), queueSnapshot.action(),
                queueSnapshot.pauseReason(), queueSnapshot.limit(),
                queueSnapshot.autoResearchPaused(), mouseX, mouseY);

        // 6) 底部提示行（操作说明 + 节点数）。放最后，压在视口边上也不怕。
        Component hint = Component.translatable("gui.voidcore.tree.hint");
        guiGraphics.drawString(this.font, hint, x + 6,
                y + this.imageHeight - 10, VoidPalette.SHADOW, false);
    }

    /** 头部的小圆点：亮 = 在线，暗 = 离线。同样只用调色板内的两色硬切。 */
    private void drawOnlineDot(GuiGraphics guiGraphics, int cx, int cy, boolean online) {
        int color = online ? VoidPalette.HIGHLIGHT : VoidPalette.DISABLED;
        guiGraphics.fill(cx, cy, cx + 4, cy + 4, VoidPalette.OUTLINE);
        guiGraphics.fill(cx + 1, cy + 1, cx + 3, cy + 3, color);
    }

    /** 视口中央的居中文案（「核心未连接网络」等）。 */
    private void drawCenteredNotice(GuiGraphics guiGraphics, Component message) {
        int centerX = (viewLeft() + viewRight()) / 2;
        int centerY = (viewTop() + viewBottom()) / 2;
        guiGraphics.drawCenteredString(this.font, message, centerX, centerY - 4,
                VoidPalette.HIGHLIGHT);
    }

    /**
     * 树是否应当绘制。三条前置条件缺一不可：
     * 有数据（READY 且非空）、终端接入网络、核心在线。
     *
     * <p>「核心未连接时节点全部不绘制」是任务第 6 条的硬要求，也是 §1.6 裁决
     * （核心离线 → 终端显示「核心未连接网络」）：画一棵点不动的树比明确说「没连上」更糟。</p>
     *
     * <p><b>布局还在后台算时不画</b>（{@code layout} 为空）：此时画不了 ——
     * 没有坐标就没有节点。{@link #blockedMessage} 会给出「正在布局…」而不是空画布。</p>
     */
    private boolean treeVisible() {
        return this.menu.isTerminalOnline() && this.menu.isCoreOnline() && !this.layout.isEmpty();
    }

    /**
     * 不画树时要说明<b>为什么</b>（不会出现空白画布）。
     *
     * <p>顺序即优先级：链路问题 → 数据问题 → 布局计算中。
     * 布局计算中<b>必须排最后</b>：若是核心掉线导致的重算，玩家该先看到「核心未连接」，
     * 而不是一个「正在布局…」—— 后者会让他以为再等等就好了。</p>
     */
    private Component blockedMessage() {
        if (!this.menu.isTerminalOnline()) {
            return Component.translatable("gui.voidcore.tree.no_network");
        }
        if (!this.menu.isCoreOnline()) {
            return Component.translatable("gui.voidcore.tree.no_core");
        }
        return switch (ClientTreeState.status()) {
            case UNAVAILABLE -> Component.translatable("voidcore.msg.upgrade.unavailable");
            case LOADING -> Component.translatable("gui.voidcore.tree.loading");
            // READY 但零节点属于异常组合（服务端应发 UNAVAILABLE），仍要给一句话。
            case READY -> ClientTreeState.snapshot().nodes().isEmpty()
                    ? Component.translatable("gui.voidcore.tree.empty")
                    // 有节点但还没装上坐标 = 后台布局在算。这是**正常**的中间态，
                    // 与上面三种「出问题了」并列但性质不同，所以文案也不同。
                    : Component.translatable("gui.voidcore.tree.layouting");
        };
    }

    /**
     * 连线：<b>唯一</b>的数据源是 {@link UpgradeNode#allPrereqIds()}。
     *
     * <p><b>Phase 5：常态只画相邻层边（{@code layer 差 == 1}）。</b>
     * 用户裁决原文：「隐藏所有跨越多层的长边，不只是隐藏交叉边」。
     * 依据是：上百个节点的树里，跨层长边会横穿整个画布，把画面搅乱；
     * 而它们的拓扑信息在悬停时用虚线补上（见 {@link #drawHoverEdges}）。</p>
     *
     * <p><b>视觉层与逻辑层必须分离</b>（用户特别强调）：隐藏长边
     * <b>不改变</b>这些依赖的效力 —— {@code UpgradeTreeValidator} 照常校验，
     * 服务端 {@code UpgradePurchaseGate} 照常按它们判定。本方法只决定「画不画」。</p>
     *
     * <p>三条必须同时成立才画一条线（§8.2 第 1 个 bug 就是缺了其中任一条）：</p>
     * <ol>
     *   <li>前置 id 出现在 {@code all / any / groups} 里 —— 不做「同层相邻就补一条」；</li>
     *   <li>该前置在布局里真实存在 —— 悬空引用直接跳过，不画半截线；</li>
     *   <li>两点不重合。</li>
     * </ol>
     *
     * <p>线宽按 {@code role}：{@code mainline} 粗（2px）、其余细（1px）—— 这是 §5.1 允许的
     * 「连线风格可参考 topologyRole」，注意它是<b>线宽</b>而不是颜色（颜色仍只表达状态）。
     * {@code leaf_reward} 天然没有出边（它是终点），所以不需要额外规则。</p>
     */
    private void drawEdges(GuiGraphics guiGraphics) {
        drawEdges(guiGraphics, false);
    }

    /**
     * @param includeLongEdges {@code false} = 常态（只画相邻层）；
     *                         {@code true} = 悬停模式（画全部前置，含跨层）
     */
    private void drawEdges(GuiGraphics guiGraphics, boolean includeLongEdges) {
        for (NodeView child : this.drawOrder) {
            UpgradeNode node = child.node();
            List<String> prereqs = node.allPrereqIds();
            if (prereqs.isEmpty()) {
                continue;
            }
            int thickness = node.role() == UpgradeNode.Role.MAINLINE ? 2 : 1;
            int ax = (int) Math.round(toScreenX(child.worldX()));
            int ay = (int) Math.round(toScreenY(child.worldY()));
            for (String prereqId : prereqs) {
                NodeView parent = this.layout.get(prereqId);
                if (parent == null) {
                    continue;   // 前置不在快照里（被隔离 / 数据包坏）：不画假线
                }
                if (!includeLongEdges && !isAdjacent(parent, child)) {
                    continue;   // 跨层长边：常态隐藏，悬停时由 drawHoverEdges 补
                }
                int bx = (int) Math.round(toScreenX(parent.worldX()));
                int by = (int) Math.round(toScreenY(parent.worldY()));
                if (ax == bx && ay == by) {
                    continue;
                }
                // 整条线都在视口外就整条丢掉。画线是「按较长轴逐像素填方块」，
                // 一棵大树在 0.5x 下一条线可能上千步 —— 不预筛会让视野外的边
                // 白吃掉每帧的开销（而且裁剪只是不显示，不是不计算）。
                if (!segmentMayTouchViewport(bx, by, ax, ay)) {
                    continue;
                }
                // 线色仍只表达状态：前置已解锁 = 这条路通了；未解锁 = 还没通。
                int color = this.menu.levelOfSlot(parent.slot()) >= 1
                        ? VoidPalette.HIGHLIGHT
                        : VoidPalette.SHADOW;
                drawLine(guiGraphics, bx, by, ax, ay, thickness, color);
            }
        }
    }

    /**
     * 悬停节点的前置关系：用<b>虚线</b>把当前节点与它的<b>全部</b>前置连起来，
     * 包括那些常态被隐藏的跨层长边。
     *
     * <p>这样玩家仍然能看到完整的前置关系，只是不必在常态下被它们干扰。</p>
     */
    private void drawHoverEdges(GuiGraphics guiGraphics) {
        NodeView hovered = this.hovered;
        if (hovered == null) {
            return;
        }
        UpgradeNode node = hovered.node();
        int ax = (int) Math.round(toScreenX(hovered.worldX()));
        int ay = (int) Math.round(toScreenY(hovered.worldY()));
        for (String prereqId : node.allPrereqIds()) {
            NodeView parent = this.layout.get(prereqId);
            if (parent == null) {
                continue;
            }
            int bx = (int) Math.round(toScreenX(parent.worldX()));
            int by = (int) Math.round(toScreenY(parent.worldY()));
            if (ax == bx && ay == by) {
                continue;
            }
            drawDashedLine(guiGraphics, bx, by, ax, ay, VoidPalette.HIGHLIGHT);
        }
    }

    /** 是否相邻层（{@code layer 差 == 1}）。跨层的边常态不画。 */
    private static boolean isAdjacent(NodeView parent, NodeView child) {
        return child.node().layer() - parent.node().layer() == 1;
    }

    /** 虚线：每 6px 画 3px，用于「悬停时补出的跨层前置关系」。 */
    private static void drawDashedLine(GuiGraphics guiGraphics,
                                       int x1, int y1, int x2, int y2, int color) {
        int dx = x2 - x1;
        int dy = y2 - y1;
        int steps = Math.max(Math.abs(dx), Math.abs(dy));
        if (steps <= 0) {
            return;
        }
        for (int i = 0; i <= steps; i++) {
            if (i % 6 >= 3) {
                continue;   // 留空，形成虚线
            }
            int x = x1 + Math.round((float) dx * i / steps);
            int y = y1 + Math.round((float) dy * i / steps);
            guiGraphics.fill(x, y, x + 1, y + 1, color);
        }
    }

    /** 线段包围盒与视口是否有交集（粗筛，允许 4px 余量给线宽）。 */
    private boolean segmentMayTouchViewport(int x1, int y1, int x2, int y2) {
        int pad = 4;
        int minX = Math.min(x1, x2) - pad;
        int maxX = Math.max(x1, x2) + pad;
        int minY = Math.min(y1, y2) - pad;
        int maxY = Math.max(y1, y2) + pad;
        return maxX >= viewLeft() && minX <= viewRight()
                && maxY >= viewTop() && minY <= viewBottom();
    }

    /**
     * 画一条粗线（用逐点小方块实现，因为 {@code vLine/hLine} 只能画正交线）。
     *
     * <p>按较长轴步进，每步填一个 {@code thickness × thickness} 的方块：
     * 在 zoom 0.5~2.0 的范围内肉眼看起来是连续的，而代价只是几十次 fill。
     * 没有引入任何渲染管线 / RenderType，保持「只用 GuiGraphics」的约束。</p>
     */
    private static void drawLine(GuiGraphics guiGraphics, int x1, int y1, int x2, int y2,
                                 int thickness, int color) {
        int dx = x2 - x1;
        int dy = y2 - y1;
        // 上界防护：拖动很远 / 极端缩放时 dx/dy 可能极大，逐像素步进会变成一次
        // 「几千次 fill」的卡顿（而且此时这条线必然整个在视口外）。
        // 4000 步以上直接不画：那是屏幕尺寸的三个数量级，肉眼本来也看不到。
        int steps = Math.max(Math.abs(dx), Math.abs(dy));
        if (steps == 0 || steps > 4000) {
            return;
        }
        int t = Math.max(1, thickness);
        int half = t / 2;
        for (int i = 0; i <= steps; i++) {
            int px = x1 + (int) Math.round((double) dx * i / steps);
            int py = y1 + (int) Math.round((double) dy * i / steps);
            guiGraphics.fill(px - half, py - half, px - half + t, py - half + t, color);
        }
    }

    /**
     * 画节点：形状由 {@code kind} 决定，颜色由状态决定，{@code RULE} 额外放大。
     *
     * <p>形状映射（§2.3「nodeType → 玩家 + UI：节点画成圆/菱/六边形」）：</p>
     * <ul>
     *   <li>{@code ROOT} / {@code NUMERIC} → 圆形</li>
     *   <li>{@code SYSTEM} → 六边形</li>
     *   <li>{@code CONTENT} → 菱形</li>
     *   <li>{@code RULE} → 方形 + 半径 13（§8.1：重要突破靠<b>尺寸</b>区分，不靠颜色）</li>
     * </ul>
     *
     * <p>形状只由 {@code kind} 决定，<b>与 category 无关</b> —— §8.2 第 2 个 bug。</p>
     */
    private void drawNodes(GuiGraphics guiGraphics) {
        // 呼吸相位：用系统毫秒而不是 tick，暂停时也能看出来（不影响任何状态判定）。
        boolean breathe = (System.currentTimeMillis() / 500L) % 2L == 0L;
        for (NodeView view : this.drawOrder) {
            int cx = (int) Math.round(toScreenX(view.worldX()));
            int cy = (int) Math.round(toScreenY(view.worldY()));
            int radius = Math.max(3, (int) Math.round(view.radius() * this.zoom));

            // 视口外整块跳过：既省绘制，也避免大坐标在 fill 里被放大成怪异的填充。
            if (cx + radius < viewLeft() || cx - radius > viewRight()
                    || cy + radius < viewTop() || cy - radius > viewBottom()) {
                continue;
            }

            NodeState state = stateOf(view.node());
            int fill = fillOf(state);
            int border = borderOf(state, breathe);

            drawShape(guiGraphics, cx, cy, radius, view.node().kind(), fill, border);

            // 中心内容：缩放足够大才画，否则一个 6px 的字会糊成一团。
            if (this.zoom >= 0.8F) {
                if (state == NodeState.LOCKED) {
                    drawLock(guiGraphics, cx, cy);   // 前置未满足：暗淡 + 锁形
                } else {
                    drawGlyph(guiGraphics, cx, cy, view.node(), state);
                }
            }
        }
    }

    /** 节点中心的首字（取本地化名字的第一个字符；中文/英文都成立）。 */
    private void drawGlyph(GuiGraphics guiGraphics, int cx, int cy, UpgradeNode node,
                           NodeState state) {
        String name = Component.translatable(node.nameKey() + ".name").getString();
        if (name.isEmpty()) {
            return;
        }
        // 用 codePoint 取首字：直接 charAt 会把代理对（emoji 等）切成半个字符，
        // 绘制时变成一个方块乱码。中文与拉丁文两种情况都不会触发，但代价为零。
        String first = new String(Character.toChars(name.codePointAt(0)));
        guiGraphics.drawCenteredString(this.font, first, cx, cy - 4, textOf(state));
    }

    /**
     * 锁形占位（前置未满足）：一个 6×5 的锁体 + 2px 的锁梁，全用 fill 拼。
     *
     * <p>不做贴图（任务 8：只做毛胚）。尺寸随 zoom 不缩放 —— 它只是一个状态指示符，
     * 固定像素在 0.8~2.0 的缩放区间里都能看清。</p>
     */
    private void drawLock(GuiGraphics guiGraphics, int cx, int cy) {
        int color = VoidPalette.HIGHLIGHT;
        // 锁梁（两侧竖条 + 顶部横条）
        guiGraphics.fill(cx - 2, cy - 4, cx - 1, cy - 1, color);
        guiGraphics.fill(cx + 1, cy - 4, cx + 2, cy - 1, color);
        guiGraphics.fill(cx - 2, cy - 5, cx + 2, cy - 4, color);
        // 锁体
        guiGraphics.fill(cx - 3, cy - 1, cx + 3, cy + 3, color);
    }

    /**
     * 按 {@code kind} 画形状：先按半径 r 铺描边色，再按 r-1 铺填充色 —— 得到 1px 的环。
     *
     * <p>用「大一圈铺色、小一圈覆盖」而不是「只画轮廓线」：轮廓线在非整数像素上会有
     * 缺角（每段各自取整），而这种做法天然闭合，且 6 种尺寸下都不会露缝。</p>
     */
    private void drawShape(GuiGraphics guiGraphics, int cx, int cy, int radius,
                           UpgradeNode.Kind kind, int fill, int border) {
        switch (kind) {
            case NUMERIC, ROOT -> {
                fillCircle(guiGraphics, cx, cy, radius, border);
                fillCircle(guiGraphics, cx, cy, Math.max(1, radius - 1), fill);
            }
            case SYSTEM -> {
                fillPolygon(guiGraphics, hexagon(cx, cy, radius), border);
                fillPolygon(guiGraphics, hexagon(cx, cy, Math.max(1, radius - 1)), fill);
            }
            case CONTENT -> {
                fillPolygon(guiGraphics, diamond(cx, cy, radius), border);
                fillPolygon(guiGraphics, diamond(cx, cy, Math.max(1, radius - 1)), fill);
            }
            case RULE -> {
                fillPolygon(guiGraphics, square(cx, cy, radius), border);
                fillPolygon(guiGraphics, square(cx, cy, Math.max(1, radius - 1)), fill);
            }
        }
    }

    /** 圆：逐行用弦长填（{@code x = ±sqrt(r²-dy²)}）。 */
    private static void fillCircle(GuiGraphics guiGraphics, int cx, int cy, int radius, int color) {
        for (int dy = -radius; dy <= radius; dy++) {
            int half = (int) Math.sqrt((double) radius * radius - (double) dy * dy);
            if (half < 0) {
                continue;
            }
            guiGraphics.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
    }

    /** 凸多边形填充：逐扫描线求交点，取最小/最大 x 之间填满（六边形/菱形/方形通用）。 */
    private static void fillPolygon(GuiGraphics guiGraphics, int[][] points, int color) {
        int n = points.length;
        if (n < 3) {
            return;
        }
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int[] p : points) {
            minY = Math.min(minY, p[1]);
            maxY = Math.max(maxY, p[1]);
        }
        for (int y = minY; y <= maxY; y++) {
            int xMin = Integer.MAX_VALUE;
            int xMax = Integer.MIN_VALUE;
            for (int i = 0; i < n; i++) {
                int[] a = points[i];
                int[] b = points[(i + 1) % n];
                if (a[1] == b[1]) {
                    // 水平边：整段参与（也覆盖顶点行，否则尖角会缺一个像素）
                    if (y == a[1]) {
                        xMin = Math.min(xMin, Math.min(a[0], b[0]));
                        xMax = Math.max(xMax, Math.max(a[0], b[0]));
                    }
                    continue;
                }
                double t = (double) (y - a[1]) / (double) (b[1] - a[1]);
                if (t < 0.0D || t > 1.0D) {
                    continue;
                }
                int x = (int) Math.round(a[0] + t * (b[0] - a[0]));
                xMin = Math.min(xMin, x);
                xMax = Math.max(xMax, x);
            }
            if (xMin <= xMax) {
                guiGraphics.fill(xMin, y, xMax + 1, y + 1, color);
            }
        }
    }

    private static int[][] hexagon(int cx, int cy, int radius) {
        int[][] out = new int[6][2];
        for (int i = 0; i < 6; i++) {
            // 从正上方开始，每 60° 一个顶点（尖顶六边形，视觉上与圆、菱形区分度足够）。
            double angle = Math.toRadians(-90.0D + 60.0D * i);
            out[i][0] = (int) Math.round(cx + Math.cos(angle) * radius);
            out[i][1] = (int) Math.round(cy + Math.sin(angle) * radius);
        }
        return out;
    }

    private static int[][] diamond(int cx, int cy, int radius) {
        return new int[][] {
                {cx, cy - radius},
                {cx + radius, cy},
                {cx, cy + radius},
                {cx - radius, cy}
        };
    }

    private static int[][] square(int cx, int cy, int radius) {
        return new int[][] {
                {cx - radius, cy - radius},
                {cx + radius, cy - radius},
                {cx + radius, cy + radius},
                {cx - radius, cy + radius}
        };
    }

    // ---- 前景层 ---------------------------------------------------------------------------

    /**
     * 前景：让父类画完面板/控件，再叠标题与悬停 tooltip。
     *
     * <p>tooltip 必须在<b>所有</b>绘制之后：它是浮层，先画会被后面的面板与节点盖掉。
     * 树不可见时不弹 tooltip —— 那时没有节点可指。</p>
     */
    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // 数据变了就重排（/reload 后自动跟上），但绝不在每帧都重排：
        // 那样玩家拖动中的树会在下一帧跳回初始位置。
        //
        // 这里同时承担「轮询后台布局结果」：syncLayout 只在数据变更时投影一次
        // （observedChangeVersion 挡住了重复投影），但 applyLayoutIfReady 必须每帧跑
        // —— 后台线程算完是异步的，没有回调能戳进渲染线程，轮询一个 volatile 引用
        // 是这里唯一不离谱的做法（代价是一次引用比较）。
        this.syncLayout();
        // 未装上布局：每帧重试一次 peek（内部会重新 request，若上次失败）。
        //
        // ⚠ 判据是「当前指纹对应的结果还没装上」而不是「layout 为空」：
        // /reload 之后 layout 里还是旧树（非空），但新指纹的结果还没算好 ——
        // 用 isEmpty() 判断会让新树永远装不进来，玩家一直看着旧树点不动。
        this.applyLayoutIfReady();
        // 重建布局后（/reload、状态从 LOADING 转 READY、或后台刚算完）重新把整棵树
        // 框进视口；数据没变时 centered 已为 true，这里什么都不做，不会干扰玩家拖过的位置。
        this.centerOnTree();
        // 每帧重置一次时代缓存：等级可能在这一帧之前刚被同步包改掉。
        this.frameEra = -1;
        // Phase 5：悬停节点每帧只算一次 —— drawHoverEdges（虚线）与 tooltip 共用同一结果。
        // 之前两处各自调 nodeAt，等于把同一次命中测试做两遍。
        this.hovered = this.treeVisible() ? nodeAt(mouseX, mouseY) : null;

        super.render(guiGraphics, mouseX, mouseY, partialTick);

        if (this.treeVisible() && this.hovered != null) {
            guiGraphics.renderComponentTooltip(
                    this.font, nodeTooltip(this.hovered), mouseX, mouseY);
        }
    }

    /**
     * 节点 tooltip：名称 → 等级 → 成本 → （不可购买时）原因。
     *
     * <p>成本<b>直接读</b> {@link UpgradeNode#costs()} 并用 {@link CostEntry#describe()}
     * 渲染，不复用 {@code Upgrade}/{@code UpgradeCost}：那一层是服务端业务适配，
     * 客户端只需要「第 n 级要什么」，而 {@code costs.get(level)} 就是那个答案。
     * 这样 GUI 显示的材料与服务端扣的材料来自同一份数据包定义
     * （{@code PowerCoreScreen} 的 M2-044 改的就是这件事，这里保持同一口径）。</p>
     *
     * <p>标签（{@code #c:ingots/copper}）<b>不展开</b>：客户端没有标签绑定上下文，
     * 展开必然为空；而且展开会丢掉「这是标签」这个信息，等于骗玩家。</p>
     */
    private List<Component> nodeTooltip(NodeView view) {
        UpgradeNode node = view.node();
        NodeState state = stateOf(node);

        List<Component> lines = new ArrayList<>(6);
        // 用 ChatFormatting.BOLD（AE2 自己也这么写，如 MemoryCardItem:293）而不是
        // withStyle(s -> s.withBold(true))：后者依赖 Style 的具体方法名，跨版本更脆。
        lines.add(Component.translatable(node.nameKey() + ".name")
                .withStyle(ChatFormatting.BOLD));

        // Phase 3 之后节点是「买 / 没买」两态，所以状态行**只有一处**。
        //
        // ⚠ 这里踩过一次：曾经无条件加一行 `lv`（"Lv %s/%s"），
        // 又在 MAXED 分支加一行 `max`。Phase 3 把两个 key 的文案都改成「已购买」之后，
        // tooltip 上就出现了两条一模一样的「已购买」。教训是
        // **状态行不能分散在两个分支里各加一次** —— 那在文案相同时看不出错。
        if (state == NodeState.MAXED) {
            lines.add(Component.translatable("gui.voidcore.upgrade.max"));
            return lines;
        }

        // 未购买：给成本 + 下一步提示（下面 switch 负责）。
        //
        // Phase 3：一次性购买只有一份价格，所以**永远取 costs.get(0)**，
        // 不再按 level 索引（旧实现是 costs.get(level)，多级时按等级取价）。
        List<CostEntry> costs = node.costs();
        CostEntry single = node.singleCost();
        if (single == null) {
            lines.add(Component.translatable("gui.voidcore.cost.free"));
        } else {
            lines.add(Component.translatable("gui.voidcore.tree.cost", single.describe()));
        }

        // 不可购买时说明原因（不静默失败）。
        switch (state) {
            // 两种可买状态都要出「点击购买」提示：只写 PURCHASABLE 会让玩家在
            // 「已买过但没满级」的节点上看到一条没有任何下一步动作的 tooltip，
            // 那正是「点不动」体感的一部分（与 tryBuy 的 isBuyable 同一口径）。
            case PURCHASABLE, UNLOCKED ->
                    lines.add(Component.translatable("gui.voidcore.tree.click_to_buy"));
            case LOCKED -> {
                if (notActive(node)) {
                    lines.add(Component.translatable("gui.voidcore.tree.blocked.not"));
                } else if (!node.isEraEntry() && approximateEra() < node.eraRank()) {
                    // 与 stateOf 同一口径：入口节点不报「时代未到」（它本来就豁免那一层，
                    // 走到这里只可能是前置未满足，下面那一支会说清楚）。
                    lines.add(Component.translatable("gui.voidcore.tree.blocked.era",
                            node.eraRank()));
                } else {
                    lines.add(Component.translatable("gui.voidcore.tree.blocked.prereq",
                            prereqProgress(node)));
                }
            }
            case UNREACHABLE -> lines.add(Component.translatable(node.enabled()
                    ? "gui.voidcore.tree.blocked.not"
                    : "gui.voidcore.tree.blocked.disabled"));
            default -> {
                // MAXED：已在上面提前 return（「已满级」那一句）
            }
        }
        return lines;
    }

    /**
     * 前置进度摘要：{@code "2/3"} 形式，取<b>进度最好</b>的那一组。
     *
     * <p>为什么取最好而不是第一个不满足的：组的「好」要用 {@code satisfied - required} 衡量，
     * 报最接近满足的那组等于告诉玩家「再补一个就能过」，比报「第 1 组差 3 个」有用。
     * 服务端 {@code UpgradeUnlockEvaluator} 报的是「第一个不满足的组」（那是权威判定），
     * 两者不矛盾：这里只是画在 tooltip 上的提示。</p>
     */
    private String prereqProgress(UpgradeNode node) {
        int bestSatisfied = 0;
        int bestRequired = 0;
        int bestMargin = Integer.MIN_VALUE;
        for (UpgradeNode.PrereqGroup group : node.effectiveGroups()) {
            int satisfied = 0;
            for (String candidate : group.nodes()) {
                NodeView ref = this.layout.get(candidate);
                if (ref != null && this.menu.levelOfSlot(ref.slot()) >= 1) {
                    satisfied++;
                }
            }
            int margin = satisfied - group.minRequired();
            if (margin > bestMargin) {
                bestMargin = margin;
                bestSatisfied = satisfied;
                bestRequired = group.minRequired();
            }
        }
        return bestSatisfied + "/" + bestRequired;
    }

    /**
     * 标题（{@code renderLabels} 的坐标系已按 {@code leftPos/topPos} 平移过，用相对坐标）。
     *
     * <p>刻意不画「物品栏」标签：本菜单零槽位、没有背包段，画出来只会误导。</p>
     */
    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.drawString(this.font, this.title, 22, 5, VoidPalette.OUTLINE, false);
    }
}
