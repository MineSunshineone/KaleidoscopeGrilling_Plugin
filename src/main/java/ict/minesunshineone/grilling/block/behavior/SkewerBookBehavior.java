package ict.minesunshineone.grilling.block.behavior;

import ict.minesunshineone.grilling.block.entity.SkewerBookController;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.momirealms.craftengine.core.entity.furniture.*;
import net.momirealms.craftengine.core.entity.furniture.behavior.*;

public final class SkewerBookBehavior extends FurnitureBehaviorTemplate {
    private final KaleidoscopeGrillingPlugin plugin;
    public SkewerBookBehavior(FurnitureDefinition definition, KaleidoscopeGrillingPlugin plugin) { super(definition); this.plugin = plugin; }
    @Override public FurnitureController createController(Furniture furniture) { return new SkewerBookController(furniture, plugin); }
}
