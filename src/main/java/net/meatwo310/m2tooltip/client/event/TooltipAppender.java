package net.meatwo310.m2tooltip.client.event;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.apache.commons.lang3.Strings;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import static net.minecraft.core.component.DataComponents.COMMON_ITEM_COMPONENTS;

@EventBusSubscriber(Dist.CLIENT)
public class TooltipAppender {
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onItemTooltip(ItemTooltipEvent event) {
        var flags = event.getFlags();
        if (!flags.isAdvanced()) return;

        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;

        List<Component> lines = new ArrayList<>();

        if (flags.hasAltDown()) {
            stack.getComponents().stream()
                    .filter(TooltipAppender::isUncommonComponent)
                    .sorted(Comparator.comparing(c -> String.valueOf(c.type())))
                    .map(TooltipAppender::parseDataComponent)
                    .forEach(lines::add);
        } else {
            return;
        }

        List<Component> toolTip = event.getToolTip();
        toolTip.add(Component.empty());
        toolTip.addAll(lines);
    }

    private static boolean isUncommonComponent(TypedDataComponent<?> component) {
        return !COMMON_ITEM_COMPONENTS.has(component.type()) ||
                !Objects.equals(COMMON_ITEM_COMPONENTS.get(component.type()), component.value());
    }

    public static Component parseDataComponent(TypedDataComponent<?> component) {
        var type = removeDefaultPrefix(String.valueOf(component.type()));
        var value = removeDefaultPrefix(String.valueOf(component.value()));
        return Component
                .empty()
                .withStyle(ChatFormatting.DARK_GRAY)
                .append(Component.literal(type).withStyle(ChatFormatting.GRAY))
                .append(": ")
                .append(StringUtil.truncateStringIfNecessary(value, Math.max(80 - type.length(), 4), true));
    }

    private static String removeDefaultPrefix(String identifier) {
        return Strings.CS.removeStart(identifier, "minecraft:");
    }
}
