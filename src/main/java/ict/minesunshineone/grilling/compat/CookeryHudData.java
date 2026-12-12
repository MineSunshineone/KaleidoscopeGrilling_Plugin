package ict.minesunshineone.grilling.compat;

import java.util.List;
import net.kyori.adventure.text.Component;

public record CookeryHudData(
        int stage,
        boolean heat,
        boolean hasOil,
        String oil,
        List<Component> ingredients,
        boolean seasoned,
        boolean integration
) { }
