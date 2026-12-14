package de.tradeview.client;

import net.minecraft.resources.Identifier;

/** Implemented by the merchant screen; shared by the reroll button, its hotkey and the find command. */
public interface TradeRerollScreen {
    void tradeview$initReroll();
    boolean tradeview$reroll();
    void tradeview$find(Identifier enchantment, int level, int maxRerolls, int maxPrice, boolean minimumLevel);
}
