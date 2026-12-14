package de.tradeview.client;

import net.minecraft.resources.Identifier;

/** Implemented by the merchant screen; shared by the reroll button, its hotkey and the find command. */
public interface TradeRerollScreen {
    /** Requests a reroll if the current villager allows it; returns whether a request was sent. */
    boolean tradeview$reroll();

    /** Starts a configurable enchanted-book search on the server. */
    void tradeview$find(Identifier enchantment, int level, int maxRerolls, int maxPrice, boolean minimumLevel);
}
