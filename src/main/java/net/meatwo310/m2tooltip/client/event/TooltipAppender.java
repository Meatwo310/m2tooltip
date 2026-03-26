package net.meatwo310.m2tooltip.client.event;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.jspecify.annotations.NonNull;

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

        DynamicOps<Tag> ops = genOps();
        DataComponentMap components = stack.getComponents();
        if (flags.hasShiftDown()) {
            DataComponentPatch patch = stack.getComponentsPatch();
            var split = patch.split();
            split.added().stream()
                    .sorted(Comparator.comparing(c -> String.valueOf(c.type())))
                    .forEach(c -> processComponent(lines, c, ops, false));
            split.removed().stream()
                    .sorted(Comparator.comparing(String::valueOf))
                    .forEach(t -> processRemovedComponent(lines, t));
        } else if (flags.hasAltDown()) {
            components.stream()
                    .filter(TooltipAppender::isUncommonComponent)
                    .sorted(Comparator.comparing(c -> String.valueOf(c.type())))
                    .forEach(c -> processComponent(lines, c, ops, false));
        } else {
            return;
        }

        if (lines.isEmpty()) return;

        List<Component> tooltip = event.getToolTip();
        tooltip.add(Component.empty());
        tooltip.addAll(lines);
    }

    private static @NonNull DynamicOps<Tag> genOps() {
        RegistryAccess registryAccess = Minecraft.getInstance().level != null
                ? Minecraft.getInstance().level.registryAccess()
                : null;
        return registryAccess != null
                ? registryAccess.createSerializationContext(NbtOps.INSTANCE)
                : NbtOps.INSTANCE;
    }

    private static boolean isUncommonComponent(TypedDataComponent<?> component) {
        return !COMMON_ITEM_COMPONENTS.has(component.type()) ||
                !Objects.equals(COMMON_ITEM_COMPONENTS.get(component.type()), component.value());
    }

    /**
     * removed な Data Component（値なし）を1行で表示する
     */
    private static void processRemovedComponent(List<Component> tooltip, DataComponentType<?> type) {
        Identifier typeId = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
        if (typeId == null) return;
        String typeIdShort = typeId.toShortString();
        addLine(tooltip, "", typeIdShort + ":", "", true);
    }

    /**
     * Data Component を NBT にエンコードする処理
     *
     * @param removed true のとき、キー・区切り・値を取り消し線で表示する
     */
    private static <T> void processComponent(List<Component> tooltip, TypedDataComponent<T> typedComponent, DynamicOps<Tag> ops, boolean removed) {
        DataComponentType<T> type = typedComponent.type();
        T value = typedComponent.value();

        Identifier typeId = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
        if (typeId == null) return;
        String typeIdShort = typeId.toShortString();

        Codec<T> codec = type.codec();
        if (codec == null) {
            addLine(tooltip, "", typeIdShort + ": ", "[Unserializable]", removed);
            return;
        }

        DataResult<Tag> result = codec.encodeStart(ops, value);
        result.ifSuccess(tag -> {
            appendTagToTooltip(tooltip, tag, typeIdShort + ": ", 0, removed);
        }).ifError(error -> {
            addLine(tooltip, "", typeIdShort + ": ", "[Error: " + error.message() + "]", removed);
        });
    }

    private static final String LIST_INDENT_FIRST = "- ";
    private static final String LIST_INDENT = "  ";

    private static void appendTagToTooltip(List<Component> tooltip, Tag tag, String prefix, int depth, boolean removed) {
        String indent = "  ".repeat(depth);
        boolean isListItem = prefix.equals(LIST_INDENT_FIRST);

        if (tag instanceof CompoundTag compound) {
            if (compound.isEmpty()) {
                String content = isListItem ? LIST_INDENT_FIRST + "{}" : prefix;
                addLine(tooltip, indent, content, "", removed);
                return;
            }
            if (!isListItem) addLine(tooltip, indent, prefix, "", removed);

            boolean first = true;
            for (String key : compound.keySet()) {
                String childPrefix = (isListItem ? (first ? LIST_INDENT_FIRST : LIST_INDENT) : "") + key + ": ";
                appendTagToTooltip(tooltip, compound.get(key), childPrefix, isListItem ? depth : depth + 1, removed);
                first = false;
            }

        } else if (tag instanceof ListTag list) {
            if (list.isEmpty()) {
                String content = isListItem ? LIST_INDENT_FIRST + "[]" : prefix;
                addLine(tooltip, indent, content, "", removed);
                return;
            }
            if (!isListItem) addLine(tooltip, indent, prefix, "", removed);

            boolean first = true;
            for (Tag value : list) {
                String childPrefix = (isListItem && !first) ? LIST_INDENT : LIST_INDENT_FIRST;
                appendTagToTooltip(tooltip, value, childPrefix, isListItem ? depth - 1 : depth, removed);
                first = false;
            }

        } else {
            addLine(tooltip, indent, prefix, tag.toString(), removed);
        }
    }

    /**
     * indent はスタイルなし、content + value に DARK_GRAY / GRAY を適用する。
     * removed=true のとき content・value に取り消し線を追加する。
     */
    private static void addLine(List<Component> tooltip, String indent, String content, String value, boolean removed) {
        MutableComponent line = Component.literal(indent).withStyle(ChatFormatting.DARK_GRAY);

        MutableComponent contentComponent = Component.literal(content).withStyle(ChatFormatting.DARK_GRAY);
        if (removed) contentComponent.withStyle(ChatFormatting.STRIKETHROUGH);
        line.append(contentComponent);

        if (!value.isEmpty()) {
            MutableComponent valueComponent = Component.literal(value).withStyle(ChatFormatting.GRAY);
            if (removed) valueComponent.withStyle(ChatFormatting.STRIKETHROUGH);
            line.append(valueComponent);
        }

        tooltip.add(line);
    }
}
