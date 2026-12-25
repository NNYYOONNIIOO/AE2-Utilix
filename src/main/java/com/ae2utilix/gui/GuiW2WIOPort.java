package com.ae2utilix.gui;

import appeng.api.config.Upgrades;
import com.ae2utilix.AE2Utilix;
import com.ae2utilix.block.TileW2WIOPort;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;

@SideOnly(Side.CLIENT)
public final class GuiW2WIOPort extends GuiContainer {
    private static final String KEY = "ae2_utilix.w2w_io_port.";
    private static final ResourceLocation BACKGROUND = texture("backpack_gui_background");
    private static final ResourceLocation UPGRADES = texture("upgrade_slot");
    private static final ResourceLocation FRAME = texture("interface_configuration_outer_frame");
    private static final ResourceLocation OFF = texture("18_18_button_off");
    private static final ResourceLocation ON = texture("18_18_button_on");
    private static final ResourceLocation SELECTED = texture("18_18_button_selected");
    private static final ResourceLocation INPUT = texture("interface_input");
    private static final ResourceLocation OUTPUT = texture("interface_output");
    private static final String[] ACTIONS = { "clear", "input", "output" };
    // Adjacent buttons share their one-pixel border. The back face is at bottom right.
    private static final int[] X = { 79, 62, 79, 96, 79, 96 };
    private static final int[] Y = { 8, 25, 25, 25, 42, 42 };
    private final TileW2WIOPort port;

    public GuiW2WIOPort(InventoryPlayer inventory, TileW2WIOPort port) {
        super(new ContainerW2WIOPort(inventory, port));
        this.port = port;
        xSize = 211;
        ySize = 166;
    }

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(AE2Utilix.MODID, "textures/guis/" + name + ".png");
    }

    private void draw(ResourceLocation image, int x, int y, int width, int height) {
        mc.getTextureManager().bindTexture(image);
        drawModalRectWithCustomSizedTexture(guiLeft + x, guiTop + y, 0, 0, width, height, width, height);
    }

    private int faceAt(int mouseX, int mouseY) {
        for (int i = X.length - 1; i >= 0; i--) {
            if (isPointInRegion(X[i] + 1, Y[i] + 1, 16, 16, mouseX, mouseY)) return i;
        }
        return -1;
    }

    private boolean redstoneAt(int mouseX, int mouseY) {
        return port.getInstalledUpgrades(Upgrades.REDSTONE) > 0 && isPointInRegion(65, 70, 103, 11, mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1, 1, 1, 1);
        draw(BACKGROUND, 0, 0, 176, 166);
        draw(UPGRADES, 179, 0, 32, 104);
        mc.getTextureManager().bindTexture(FRAME);
        drawScaledCustomSizeModalRect(guiLeft + 62, guiTop + 8, 0, 0, 26, 26, 52, 52, 26, 26);
        int hovered = faceAt(mouseX, mouseY);
        for (int i = 0; i < X.length; i++) {
            int role = port.mode(i);
            draw(i == hovered ? SELECTED : role == TileW2WIOPort.POWER ? OFF : ON, X[i], Y[i], 18, 18);
            if (role != TileW2WIOPort.POWER) {
                draw(role == TileW2WIOPort.INPUT ? INPUT : OUTPUT, X[i] + 5, Y[i] + 4, 8, 8);
            }
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        fontRenderer.drawSplitString(I18n.format("tile.ae2_utilix.w2w_io_port.name"), 8, 6, 51, 0x413f54);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, 72, 0x413f54);
        if (port.getInstalledUpgrades(Upgrades.REDSTONE) > 0) {
            String mode = I18n.format(KEY + "redstone." + port.redstoneMode().name().toLowerCase(Locale.ROOT));
            fontRenderer.drawString(mode, 168 - fontRenderer.getStringWidth(mode), 72,
                    redstoneAt(mouseX, mouseY) ? 0x23699b : 0x413f54);
        }
    }

    private static String clickHint(int mode, boolean reverse) {
        String action = ACTIONS[TileW2WIOPort.nextMode(mode, reverse)];
        return I18n.format(KEY + (reverse ? "right_click" : "left_click"), I18n.format(KEY + "action." + action));
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        super.drawScreen(mouseX, mouseY, partialTicks);
        renderHoveredToolTip(mouseX, mouseY);
        int face = faceAt(mouseX, mouseY);
        if (face >= 0) {
            int mode = port.mode(face);
            drawHoveringText(Arrays.asList(clickHint(mode, false), clickHint(mode, true)), mouseX, mouseY);
        } else if (redstoneAt(mouseX, mouseY)) {
            drawHoveringText(I18n.format(KEY + "redstone.change"), mouseX, mouseY);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
        int face = faceAt(mouseX, mouseY);
        if (face >= 0 && (button == 0 || button == 1)) {
            mc.playerController.sendEnchantPacket(inventorySlots.windowId,
                    face + (button == 1 ? ContainerW2WIOPort.REVERSE_OFFSET : 0));
        } else if (button == 0 && redstoneAt(mouseX, mouseY)) {
            mc.playerController.sendEnchantPacket(inventorySlots.windowId, ContainerW2WIOPort.REDSTONE_BUTTON);
        } else {
            super.mouseClicked(mouseX, mouseY, button);
        }
    }
}
