package io.github.rs0325.ashenfrontier.core.equipment;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** 手部位（HANDS）に右クリックで即装着・交換できる手袋アイテム。 */
public class HandEquipmentItem extends Item {
    public HandEquipmentItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return HandEquipment.equipOrSwap(level, player, hand);
    }
}
