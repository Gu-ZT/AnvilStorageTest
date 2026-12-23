package dev.anvilcraft.storagetest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.anvilcraft.storagetest.client.StorageScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.util.Objects;

/// 用游戏窗口的实际缩放比例投递输入，不移动桌面指针，也不直接调用菜单的转移和搜索方法。
final class StorageScreenInput {
    private final Minecraft client;
    private final StorageScreen screen;

    StorageScreenInput(Minecraft client) {
        this.client = client;
        this.screen = (StorageScreen) Objects.requireNonNull(client.gui.screen());
    }

    void hover(int x, int y) {
        var window = this.client.getWindow();
        double mouseX = (this.screen.getLeftPos() + x + 0.5) * window.getScreenWidth() / window.getGuiScaledWidth();
        double mouseY = (this.screen.getTopPos() + y + 0.5) * window.getScreenHeight() / window.getGuiScaledHeight();
        this.client.mouseHandler.onMove(window.handle(), mouseX, mouseY, 0, 0);
    }

    void click(int x, int y) {
        this.click(x, y, InputConstants.MOUSE_BUTTON_LEFT, 0);
    }

    void click(int x, int y, int button, int modifiers) {
        this.hover(x, y);
        long handle = this.client.getWindow().handle();
        var info = new MouseButtonInfo(button, modifiers);
        this.client.mouseHandler.onButton(handle, info, InputConstants.PRESS);
        this.client.mouseHandler.onButton(handle, info, InputConstants.RELEASE);
    }

    void scroll(int delta) {
        this.hover(18, 52);
        this.client.mouseHandler.onScroll(this.client.getWindow().handle(), 0, delta);
    }

    void search(String text) {
        this.click(36, 30);
        long handle = this.client.getWindow().handle();
        this.key(InputConstants.KEY_A, 'a', InputConstants.MOD_CONTROL);
        this.key(InputConstants.KEY_BACKSPACE, 8, 0);
        for (int codepoint : text.codePoints().toArray()) {
            // 背包快捷键不能吞掉搜索框中输入的 e。
            if (codepoint == 'e') {
                this.key(InputConstants.KEY_E, 'e', 0);
            }
            this.client.keyboardHandler.textInput(handle, Character.toString(codepoint));
        }
        this.hover(85, 15);
    }

    private void key(int key, int keycode, int modifiers) {
        long handle = this.client.getWindow().handle();
        var event = new KeyEvent(key, keycode, modifiers, false);
        this.client.keyboardHandler.keyPress(handle, InputConstants.PRESS, event);
        this.client.keyboardHandler.keyPress(handle, InputConstants.RELEASE, event);
    }
}
