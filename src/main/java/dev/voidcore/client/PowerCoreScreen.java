package dev.voidcore.client;

import dev.voidcore.logic.Upgrade;
import dev.voidcore.logic.UpgradeTree;
import dev.voidcore.menu.PowerCoreMenu;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;

/**
 * 发电核心 GUI 的绘制（PLAN §7.5）。
 *
 * <p>约束：只用原版 {@link GuiGraphics}（{@code fill}/{@code drawString}），不引入任何 GUI 库，
 * 也不新增贴图（PLAN §4.2 零 PNG）。布局全部是常量 + 相对 {@code leftPos/topPos} 的偏移，
 * 换分辨率/窗口尺寸也不会错位。</p>
 *
 * <p>升级按钮**只发 vanilla 的按钮包**：{@code minecraft.gameMode.handleInventoryButtonClick(
 * menu.containerId, nodeIndex)} → 服务端 {@link PowerCoreMenu#clickMenuButton}。这样不需要
 * 自定义网络包，也不需要服务端注册任何额外 handler（PLAN §7.5 / §9 红线 1）。</p>
 */
public class PowerCoreScreen extends AbstractContainerScreen<PowerCoreMenu> {

    // ---- 布局常量（PLAN §7.5 布局表）----
    /** 面板底色 / 边框色。 */
    private static final int PANEL_BG = 0xFFC6C6C6;
    private static final int PANEL_BORDER = 0xFF8B8B8B;
    /** 联系度竖条：外框 (10,20)–(26,120)，纯原版填充，不需要贴图。 */
    private static final int BAR_X = 10;
    private static final int BAR_Y = 20;
    private static final int BAR_W = 16;
    private static final int BAR_H = 100;
    private static final int BAR_BG = 0xFF2B2B2B;
    /** 状态行 / 升级列表的左边距（竖条右侧）。 */
    private static final int COL_X = 34;
    private static final int COL_RIGHT = 168;
    private static final int STATUS_Y = 22;
    private static final int STATUS_STEP = 12;
    /** 升级行：3 行（{@code UpgradeTree.all()} 前 3 个 = M1 的 bandwidth/contact/output）。 */
    private static final int ROWS = 3;
    private static final int ROW_Y = 64;
    private static final int ROW_STEP = 22;
    private static final int ROW_BG = 0xFFB8B8B8;
    /** 升级按钮：右侧固定宽度，高度 16（原版按钮标准高度）。 */
    private static final int BTN_X = 110;
    private static final int BTN_W = 56;
    private static final int BTN_H = 16;
    private static final int TEXT_COLOR = 0x404040;
    private static final int TEXT_DIM = 0x707070;
    private static final int COLOR_DARK = 0xFF373737;

    /** {@code init()} 里重建；每帧刷新标签与可用状态（等级来自 ContainerData）。 */
    private final Button[] upgradeButtons = new Button[ROWS];

    public PowerCoreScreen(PowerCoreMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        // PLAN §7.5 取标准窗口尺寸。
        this.imageWidth = 176;
        this.imageHeight = 166;
    }

    // ---- 控件 -----------------------------------------------------------------------------

    /**
     * 建 3 个升级按钮：{@code id} = 节点下标，点击只发 vanilla 按钮包
     * （{@link net.minecraft.client.multiplayer.MultiPlayerGameMode#handleInventoryButtonClick}）。
     */
    @Override
    protected void init() {
        super.init();
        List<Upgrade> nodes = UpgradeTree.all();
        int rows = Math.min(ROWS, nodes.size());
        for (int i = 0; i < rows; i++) {
            final int index = i; // 匿名/lambda 捕获：必须是 effectively final
            int y = this.topPos + ROW_Y + i * ROW_STEP;
            Button button = Button.builder(upgradeLabel(nodes.get(i)),
                            b -> this.onUpgradeClick(index))
                    .bounds(this.leftPos + BTN_X, y - 1, BTN_W, BTN_H)
                    .build();
            this.upgradeButtons[i] = button;
            this.addRenderableWidget(button);
        }
    }

    /** 按钮点击：交给服务端的 {@link PowerCoreMenu#clickMenuButton} 处理，不做任何本地预测。 */
    private void onUpgradeClick(int nodeIndex) {
        if (this.minecraft == null || this.minecraft.gameMode == null) {
            return;
        }
        this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, nodeIndex);
    }

    /** 按钮文案：{@code 升级 1/3}，满级显示「已满级」（等级来自 ContainerData，不本地猜）。 */
    private Component upgradeLabel(Upgrade node) {
        int level = this.menu.getData(PowerCoreMenu.DATA_LEVEL_0 + UpgradeTree.indexOf(node.id()));
        int max = node.maxLevel();
        return level >= max
                ? Component.translatable("gui.voidcore.upgrade.max")
                : Component.translatable("gui.voidcore.upgrade.button", level, max);
    }

    // ---- 绘制 -----------------------------------------------------------------------------

    /**
     * 背景层（PLAN §7.5 布局表）：灰底 + 边框 + 联系度竖条（含刻度）+ 升级行底。
     *
     * <p>竖条高度按 {@code DATA_CONTACT}（千分比）自底向上填充，颜色随联系度由暗绿到亮绿；
     * 右侧每 25% 一根刻度线，肉眼即可读出当前百分比。</p>
     */
    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // 面板底 + 四边细框（原版 GUI 风格，不依赖贴图）。
        guiGraphics.fill(x, y, x + this.imageWidth, y + this.imageHeight, PANEL_BG);
        guiGraphics.fill(x, y, x + this.imageWidth, y + 1, PANEL_BORDER);
        guiGraphics.fill(x, y + this.imageHeight - 1, x + this.imageWidth, y + this.imageHeight, PANEL_BORDER);
        guiGraphics.fill(x, y, x + 1, y + this.imageHeight, PANEL_BORDER);
        guiGraphics.fill(x + this.imageWidth - 1, y, x + this.imageWidth, y + this.imageHeight, PANEL_BORDER);

        // 联系度竖条：外框 → 槽 → 填充 → 刻度。
        guiGraphics.fill(x + BAR_X - 1, y + BAR_Y - 1,
                x + BAR_X + BAR_W + 1, y + BAR_Y + BAR_H + 1, COLOR_DARK);
        guiGraphics.fill(x + BAR_X, y + BAR_Y, x + BAR_X + BAR_W, y + BAR_Y + BAR_H, BAR_BG);
        int permille = Mth.clamp(this.menu.getData(PowerCoreMenu.DATA_CONTACT), 0, 1000);
        int filled = Math.round(BAR_H * (permille / 1000.0F));
        if (filled > 0) {
            guiGraphics.fill(x + BAR_X, y + BAR_Y + BAR_H - filled,
                    x + BAR_X + BAR_W, y + BAR_Y + BAR_H, contactColor(permille));
        }
        for (int i = 0; i <= 4; i++) {
            int tickY = y + BAR_Y + BAR_H - BAR_H * i / 4;
            guiGraphics.fill(x + BAR_X + BAR_W + 1, tickY, x + BAR_X + BAR_W + 5, tickY + 1, COLOR_DARK);
        }

        // 状态区与升级区的分隔线 + 升级行底（让文字/按钮有落点）。
        guiGraphics.fill(x + COL_X, y + STATUS_Y + STATUS_STEP * 3 - 2,
                x + COL_RIGHT, y + STATUS_Y + STATUS_STEP * 3 - 1, PANEL_BORDER);
        List<Upgrade> nodes = UpgradeTree.all();
        int rows = Math.min(ROWS, nodes.size());
        for (int i = 0; i < rows; i++) {
            int rowY = y + ROW_Y + i * ROW_STEP;
            guiGraphics.fill(x + COL_X, rowY - 2, x + COL_RIGHT, rowY + BTN_H - 1, ROW_BG);
        }
    }

    /** 只画标题，跳过父类的「库存」标签（本菜单没有槽位，默认 y=72 会压到升级列表）。 */
    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.drawString(this.font, this.title, this.titleLabelX, this.titleLabelY, TEXT_COLOR, false);
    }

    /**
     * 前景层：先刷新按钮文案（等级来自 ContainerData），再让父类画背景/控件，
     * 最后叠状态文字与升级列表文字。
     *
     * <p>文字放在 {@code super.render} 之后：{@code renderBg} 会整块填充底色，
     * 先画的话会被盖掉。</p>
     */
    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.refreshButtons();
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        int x = this.leftPos;
        int y = this.topPos;
        int contact = Mth.clamp(this.menu.getData(PowerCoreMenu.DATA_CONTACT), 0, 1000);
        int emaMilli = this.menu.getData(PowerCoreMenu.DATA_EMA_RATE);
        int aePerTickX100 = this.menu.getData(PowerCoreMenu.DATA_AE_PER_TICK);
        int mode = this.menu.getData(PowerCoreMenu.DATA_MODE);

        // 联系度百分比（竖条正下方）。
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.contact",
                        String.format(Locale.ROOT, "%.1f", contact / 10.0)),
                x + 8, y + BAR_Y + BAR_H + 6, TEXT_COLOR, false);

        // 状态 3 行：AE/t、模式、投料速率。
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.ae_per_tick",
                        String.format(Locale.ROOT, "%.2f", aePerTickX100 / 100.0)),
                x + COL_X, y + STATUS_Y, TEXT_COLOR, false);
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.mode", modeName(mode)),
                x + COL_X, y + STATUS_Y + STATUS_STEP, TEXT_COLOR, false);
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.rate",
                        String.format(Locale.ROOT, "%.3f", emaMilli / 1000.0)),
                x + COL_X, y + STATUS_Y + STATUS_STEP * 2, TEXT_COLOR, false);

        // 升级列表：节点名 + Lv x/max（按钮自己在 refreshButtons 里维护）。
        List<Upgrade> nodes = UpgradeTree.all();
        int rows = Math.min(ROWS, nodes.size());
        for (int i = 0; i < rows; i++) {
            Upgrade node = nodes.get(i);
            int level = this.menu.getData(PowerCoreMenu.DATA_LEVEL_0 + i);
            int rowY = y + ROW_Y + i * ROW_STEP;
            guiGraphics.drawString(this.font, Component.translatable(node.nameKey() + ".name"),
                    x + COL_X, rowY, TEXT_COLOR, false);
            guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.upgrade.lv",
                            level, node.maxLevel()),
                    x + COL_X, rowY + 10, TEXT_DIM, false);
        }
    }

    /** 每帧按服务端同步过来的等级刷新按钮可用性（满级置灰，不本地猜等级）。 */
    private void refreshButtons() {
        List<Upgrade> nodes = UpgradeTree.all();
        int rows = Math.min(ROWS, nodes.size());
        for (int i = 0; i < rows; i++) {
            Button button = this.upgradeButtons[i];
            if (button == null) {
                continue;
            }
            Upgrade node = nodes.get(i);
            int level = this.menu.getData(PowerCoreMenu.DATA_LEVEL_0 + i);
            button.active = level < node.maxLevel();
            button.setMessage(upgradeLabel(node));
        }
    }

    /** 模式 → 本地化名（ContainerData 里的 0/1/2 与 {@code PowerCoreMenu.MODE_*} 对应）。 */
    private static Component modeName(int mode) {
        return switch (mode) {
            case PowerCoreMenu.MODE_AE -> Component.translatable("gui.voidcore.mode.ae");
            case PowerCoreMenu.MODE_FE -> Component.translatable("gui.voidcore.mode.fe");
            default -> Component.translatable("gui.voidcore.mode.offline");
        };
    }

    /** 联系度颜色：0‰ 暗绿 → 1000‰ 亮绿（纯 RGB 计算，不用贴图）。 */
    private static int contactColor(int permille) {
        int r = 0x40 + 0x80 * permille / 1000;
        int g = 0x80 + 0x70 * permille / 1000;
        return 0xFF000000 | (r << 16) | (g << 8) | 0x50;
    }
}
