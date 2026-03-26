package net.meatwo310.m2tooltip.client.event;

import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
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

        if (flags.hasControlDown()) {
            stack.getComponents().stream()
                    .filter(component -> flags.hasAltDown() || isUncommonComponent(component))
                    .sorted(Comparator.comparing(c -> String.valueOf(c.type())))
                    .map(TooltipAppender::parseDataComponent)
                    .forEach(lines::addAll);
        } else if (flags.hasAltDown()) {
            stack.getComponents().stream()
                    .sorted(Comparator.comparing(c -> String.valueOf(c.type())))
                    .map(TooltipAppender::parseDataComponentSimple)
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

    public static List<Component> parseDataComponent(TypedDataComponent<?> component) {
        var typeName = removeDefaultPrefix(String.valueOf(component.type()));
        List<Component> lines = new ArrayList<>();

        // ヘッダー行
        lines.add(Component.empty()
                .withStyle(ChatFormatting.DARK_GRAY)
                .append(Component.literal(typeName).withStyle(ChatFormatting.GRAY))
                .append(":"));

        // Codec で Tag に変換（codec が null = 非永続コンポーネントはフォールバック）
        Tag tag = encodeToTag(component);
        if (tag != null) {
            renderTag(tag, 1, lines);
        } else {
            LogUtils.getLogger().info("Falled back to toString for component {} of type {}", component.value(), component.type());
            lines.add(indent(1, Component.literal(
                    StringUtil.truncateStringIfNecessary(String.valueOf(component.value()), 60, true)).withStyle(ChatFormatting.WHITE)));
        }

        return lines;
    }

    private static <T> Tag encodeToTag(TypedDataComponent<T> component) {
        var codec = component.type().codec();
        if (codec == null) return null;
        return codec.encodeStart(NbtOps.INSTANCE, component.value())
                .result()
                .orElse(null);
    }

    private static void renderTag(Tag tag, int depth, List<Component> lines) {
        if (tag instanceof CompoundTag compound) {
            for (String key : compound.keySet()) {
                Tag child = compound.get(key);
                if (child instanceof CompoundTag || child instanceof ListTag) {
                    // 子もネストがあるので再帰
                    lines.add(indent(depth,
                            Component.literal(key + ":").withStyle(ChatFormatting.GRAY)));
                    renderTag(child, depth + 1, lines);
                } else {
                    lines.add(indent(depth,
                            Component.literal(key + ": ").withStyle(ChatFormatting.GRAY)
                                    .append(Component.literal(String.valueOf(child)).withStyle(ChatFormatting.WHITE))));
                }
            }
        } else if (tag instanceof ListTag list) {
            for (int i = 0; i < list.size(); i++) {
                lines.add(indent(depth,
                        Component.literal("[" + i + "]:").withStyle(ChatFormatting.GRAY)));
                renderTag(list.get(i), depth + 1, lines);
            }
        } else {
            lines.add(indent(depth,
                    Component.literal(String.valueOf(tag)).withStyle(ChatFormatting.WHITE)));
        }
    }

    private static MutableComponent indent(int depth, MutableComponent content) {
        return Component.empty()
                .withStyle(ChatFormatting.DARK_GRAY)
                .append(Component.literal("  ".repeat(depth)))
                .append(content);
    }

    private static String removeDefaultPrefix(String identifier) {
        return Strings.CS.removeStart(identifier, "minecraft:");
    }

    public static Component parseDataComponentSimple(TypedDataComponent<?> component) {
        var type = removeDefaultPrefix(String.valueOf(component.type()));
        var value = removeDefaultPrefix(String.valueOf(component.value()));
        return Component
                .empty()
                .withStyle(ChatFormatting.DARK_GRAY)
                .append(Component.literal(type).withStyle(ChatFormatting.GRAY))
                .append(": ")
                .append(StringUtil.truncateStringIfNecessary(value, Math.max(80 - type.length(), 4), true));
    }
}
