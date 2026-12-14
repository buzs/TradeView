package de.tradeview.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

public final class TradeViewSettingsScreen extends TradeViewConfigScreen {
    private Button hotkeyButton;
    private Button unlimitedButton;
    private boolean capturing;
    private final Set<Integer> heldKeys = new HashSet<>();
    private int firstKey = -1;
    private int secondKey = -1;
    private EditBox searchRolls;
    private EditBox searchPrice;
    private CycleButton<Boolean> minimumLevelButton;

    public TradeViewSettingsScreen(Screen parent) { super(parent); }

    @Override protected int optionsTop() { return Math.max(24, height / 2 - 130); }

    @Override protected int addExtraOptions(int y) {
        hotkeyButton = addRenderableWidget(Button.builder(hotkeyLabel(), button -> {
            capturing = true;
            heldKeys.clear();
            firstKey = secondKey = -1;
            updateLabel();
        }).bounds(width / 2 - 100, y, 200, 20).build());
        hotkeyButton.setTooltip(Tooltip.create(Component.translatable("tradeview.config.autoTrade.hint")));
        unlimitedButton = addRenderableWidget(Button.builder(unlimitedLabel(), button ->
            UnlimitedTradesClient.setEnabled(!UnlimitedTradesClient.isEnabled()))
            .bounds(width / 2 - 100, y + 30, 200, 20).build());
        UnlimitedTradesClient.refresh();
        updateUnlimitedButton();
        Button updateCheck = addRenderableWidget(Button.builder(updateCheckLabel(), button -> {
            TradeViewConfig.setUpdateCheckEnabled(!TradeViewConfig.isUpdateCheckEnabled());
            button.setMessage(updateCheckLabel());
        }).bounds(width / 2 - 100, y + 60, 200, 20).build());
        updateCheck.setTooltip(Tooltip.create(Component.translatable("tradeview.config.updateCheck.hint")));
        Button reroll = addRenderableWidget(Button.builder(rerollLabel(), button -> {
            TradeViewConfig.setRerollEnabled(!TradeViewConfig.isRerollEnabled());
            button.setMessage(rerollLabel());
        }).bounds(width / 2 - 100, y + 90, 200, 20).build());
        reroll.setTooltip(Tooltip.create(Component.translatable("tradeview.config.reroll.hint",
            TradeRerollHotkey.KEY.getTranslatedKeyMessage())));

        int finderY = y + 116;
        addRenderableWidget(net.minecraft.client.gui.components.StringWidget.builder(
            Component.translatable("tradeview.find.settings.title"), font)
            .bounds(width / 2 - 100, finderY, 200, 18).build());

        addRenderableWidget(net.minecraft.client.gui.components.StringWidget.builder(
            Component.translatable("tradeview.find.settings.maxRerolls"), font)
            .bounds(width / 2 - 100, finderY + 20, 95, 12).build());
        addRenderableWidget(net.minecraft.client.gui.components.StringWidget.builder(
            Component.translatable("tradeview.find.settings.maxPrice"), font)
            .bounds(width / 2 + 5, finderY + 20, 95, 12).build());

        searchRolls = new EditBox(font, width / 2 - 100, finderY + 34, 95, 20,
            Component.translatable("tradeview.find.settings.maxRerolls"));
        searchRolls.setValue(Integer.toString(TradeFindClient.maxRerolls()));
        searchRolls.setFilter(value -> value.isEmpty() || value.matches("\\d{1,5}"));
        addRenderableWidget(searchRolls);
        searchRolls.setHint(Component.translatable("tradeview.find.settings.maxRerolls"));
        searchRolls.setTooltip(Tooltip.create(Component.translatable("tradeview.find.settings.maxRerolls.hint")));

        searchPrice = new EditBox(font, width / 2 + 5, finderY + 34, 95, 20,
            Component.translatable("tradeview.find.settings.maxPrice"));
        searchPrice.setValue(TradeFindClient.maxPrice() < 0 ? "" : Integer.toString(TradeFindClient.maxPrice()));
        searchPrice.setFilter(value -> value.isEmpty() || value.matches("\\d{1,2}"));
        addRenderableWidget(searchPrice);
        searchPrice.setHint(Component.translatable("tradeview.find.settings.maxPrice"));
        searchPrice.setTooltip(Tooltip.create(Component.translatable("tradeview.find.settings.maxPrice.hint")));

        minimumLevelButton = addRenderableWidget(CycleButton.onOffBuilder(TradeFindClient.minimumLevel())
            .create(width / 2 - 100, finderY + 58, 200, 20,
                Component.translatable("tradeview.find.settings.minimumLevel"),
                (button, value) -> TradeFindClient.setMinimumLevel(value)));
        minimumLevelButton.setTooltip(Tooltip.create(Component.translatable("tradeview.find.settings.minimumLevel.hint")));

        Button saveFinder = addRenderableWidget(Button.builder(
            Component.translatable("tradeview.find.settings.apply"), button -> saveFinderSettings())
            .bounds(width / 2 - 100, finderY + 73, 200, 20).build());
        saveFinder.setTooltip(Tooltip.create(Component.translatable("tradeview.find.settings.hint")));
        return finderY + 110;
    }

    private void saveFinderSettings() {
        int rolls;
        try { rolls = Integer.parseInt(searchRolls.getValue()); }
        catch (NumberFormatException ignored) { rolls = 1000; }
        int price = -1;
        if (!searchPrice.getValue().isBlank()) {
            try { price = Integer.parseInt(searchPrice.getValue()); }
            catch (NumberFormatException ignored) { price = -1; }
        }
        TradeFindClient.setMaxRerolls(rolls);
        TradeFindClient.setMaxPrice(price);
        TradeFindClient.setMinimumLevel(minimumLevelButton.getValue());
        searchRolls.setValue(Integer.toString(TradeFindClient.maxRerolls()));
        searchPrice.setValue(TradeFindClient.maxPrice() < 0 ? "" : Integer.toString(TradeFindClient.maxPrice()));
    }

    private Component rerollLabel() {
        return Component.translatable("tradeview.config.reroll", Component.translatable(
            TradeViewConfig.isRerollEnabled() ? "options.on" : "options.off"));
    }

    private Component updateCheckLabel() {
        return Component.translatable("tradeview.config.updateCheck", Component.translatable(
            TradeViewConfig.isUpdateCheckEnabled() ? "options.on" : "options.off"));
    }

    private Component unlimitedLabel() {
        return Component.translatable("tradeview.config.unlimitedTrades", Component.translatable(
            !UnlimitedTradesClient.isSupported() ? "tradeview.config.unlimitedTrades.unavailable"
                : UnlimitedTradesClient.isEnabled() ? "options.on" : "options.off"));
    }

    private void updateUnlimitedButton() {
        unlimitedButton.setMessage(unlimitedLabel());
        unlimitedButton.active = UnlimitedTradesClient.canChange();
        unlimitedButton.setTooltip(Tooltip.create(Component.translatable(!UnlimitedTradesClient.isSupported()
            ? "tradeview.config.unlimitedTrades.requiresServer" : !UnlimitedTradesClient.canChange()
                ? "tradeview.config.unlimitedTrades.requiresOperator" : "tradeview.config.unlimitedTrades.hint")));
    }

    @Override public void tick() {
        super.tick();
        updateUnlimitedButton();
    }

    private Component hotkeyLabel() {
        Component binding = AutoTradeHotkey.bindingLabel();
        if (capturing) binding = firstKey == -1 ? Component.translatable("tradeview.config.autoTrade.pressKey")
            : AutoTradeHotkey.label(firstKey).copy().append(secondKey == -1 ? " …" : " + ")
                .append(secondKey == -1 ? Component.empty() : AutoTradeHotkey.label(secondKey));
        return Component.translatable("tradeview.config.autoTrade.key", binding);
    }

    private void updateLabel() { hotkeyButton.setMessage(hotkeyLabel()); }

    private void finishCapture(boolean save) {
        if (save) {
            int primary = secondKey == -1 ? firstKey : secondKey;
            int modifier = secondKey == -1 ? -1 : firstKey;
            if (secondKey != -1 && AutoTradeHotkey.isModifier(secondKey) && !AutoTradeHotkey.isModifier(firstKey)) {
                primary = firstKey;
                modifier = secondKey;
            }
            TradeViewConfig.setAutoTradeHotkey(AutoTradeHotkey.name(primary), AutoTradeHotkey.name(modifier));
        }
        capturing = false;
        heldKeys.clear();
        updateLabel();
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (!capturing) return super.keyPressed(event);
        if (event.key() == InputConstants.KEY_ESCAPE) {
            firstKey = secondKey = -1;
            finishCapture(true);
            return true;
        }
        int key = AutoTradeHotkey.normalize(event.key());
        if (key == InputConstants.UNKNOWN.getValue() || heldKeys.contains(key)) return true;
        if (firstKey == -1) firstKey = key;
        else if (secondKey == -1 && key != firstKey) secondKey = key;
        else return true;
        heldKeys.add(key);
        updateLabel();
        return true;
    }

    @Override public boolean keyReleased(KeyEvent event) {
        if (!capturing) return super.keyReleased(event);
        heldKeys.remove(AutoTradeHotkey.normalize(event.key()));
        if (firstKey != -1 && heldKeys.isEmpty()) finishCapture(true);
        return true;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (capturing) finishCapture(false);
        return super.mouseClicked(event, doubleClick);
    }

    @Override public void onClose() {
        saveFinderSettings();
        super.onClose();
    }
}
