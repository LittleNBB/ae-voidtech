package dev.voidcore.client;

import dev.voidcore.menu.VoidComponentWorkbenchMenu;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * 虚空元件工作台界面。
 *
 * <p>与本模组其它界面一致：不贴图，全部用 {@code fill} 程序化绘制。</p>
 *
 * <p>「已装模块」是渲染出来的列表而不是槽位 —— 点击某一行发
 * {@code handleInventoryButtonClick}，服务端按下标取 typeId 再拆。</p>
 */
public final class VoidComponentWorkbenchScreen extends AbstractContainerScreen<VoidComponentWorkbenchMenu> {

    private static final int LIST_X = 30;
    private static final int LIST_WIDTH = 116;
    private static final int LIST_TOP = 40;
    private static final int ROW_HEIGHT = 18;
    private static final int MAX_ROWS = 4;

    public VoidComponentWorkbenchScreen(VoidComponentWorkbenchMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 176;
        this.imageHeight = 200;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xff352d47);
        graphics.fill(leftPos + 1, topPos + 1, leftPos + imageWidth - 1, topPos + imageHeight - 1, 0xff191622);
        // 设备槽与模块输入槽的底色，位置与菜单里的 addSlot 一一对应。
        graphics.fill(leftPos + 25, topPos + 17, leftPos + 44, topPos + 36, 0xff282136);
        graphics.fill(leftPos + 133, topPos + 17, leftPos + 152, topPos + 36, 0xff282136);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 8, 6, 0xffefe8ff, false);
        if (!menu.hasDevice()) {
            graphics.drawString(font, Component.translatable("gui.voidcore.component_workbench.empty"),
                    8, 46, 0xffc8b7df, false);
            return;
        }
        List<ItemStack> modules = menu.getModuleList();
        for (int i = 0; i < Math.min(modules.size(), MAX_ROWS); i++) {
            int y = LIST_TOP + i * ROW_HEIGHT;
            graphics.fill(LIST_X, y, LIST_X + LIST_WIDTH, y + ROW_HEIGHT - 2, 0xff282136);
            ItemStack module = modules.get(i);
            graphics.renderItem(module, LIST_X + 1, y + 1);
            Component name = module.getHoverName();
            if (module.getCount() > 1) {
                name = name.copy().append(" ×" + module.getCount());
            }
            graphics.drawString(font, name, LIST_X + 20, y + 5, 0xffefe8ff, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && minecraft != null && minecraft.gameMode != null) {
            int rows = Math.min(menu.getModuleList().size(), MAX_ROWS);
            for (int i = 0; i < rows; i++) {
                int y = topPos + LIST_TOP + i * ROW_HEIGHT;
                if (mouseX >= leftPos + LIST_X && mouseX < leftPos + LIST_X + LIST_WIDTH
                        && mouseY >= y && mouseY < y + ROW_HEIGHT - 2) {
                    // Shift+点击 = 一次拆光这一种。
                    int id = hasShiftDown() ? i + VoidComponentWorkbenchMenu.ALL_OFFSET : i;
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
