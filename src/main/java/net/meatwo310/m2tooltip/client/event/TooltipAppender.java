package net.meatwo310.m2tooltip.client.event;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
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
import net.minecraft.world.item.TooltipFlag;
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

    // --- Nested types ---

    /**
     * Visual style applied to tooltip lines.
     * REMOVED: DARK_GRAY + STRIKETHROUGH (key and value).
     * 将来 DIMMED（Alt+Shift の共通コンポーネント用）を追加予定。
     */
    private enum LineStyle {
        NORMAL,
        REMOVED
    }

    // --- Event handler ---

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onItemTooltip(ItemTooltipEvent event) {
        var flags = event.getFlags();
        if (!flags.isAdvanced()) return;

        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;

        List<Component> lines = collectLines(stack, flags);
        if (lines.isEmpty()) return;

        List<Component> tooltip = event.getToolTip();
        tooltip.add(Component.empty());
        tooltip.addAll(lines);
    }

    private static List<Component> collectLines(ItemStack stack, TooltipFlag flags) {
        List<Component> lines = new ArrayList<>();
        DynamicOps<Tag> ops = createOps();

        if (flags.hasShiftDown()) {
            DataComponentPatch patch = stack.getComponentsPatch();
            var split = patch.split();
            split.added().stream()
                    .sorted(Comparator.comparing(c -> String.valueOf(c.type())))
                    .forEach(c -> appendComponent(lines, c, ops, LineStyle.NORMAL));
            split.removed().stream()
                    .sorted(Comparator.comparing(String::valueOf))
                    .forEach(t -> appendRemovedComponent(lines, t, LineStyle.REMOVED));
        } else if (flags.hasAltDown()) {
            stack.getComponents().stream()
                    .filter(TooltipAppender::isUncommonComponent)
                    .sorted(Comparator.comparing(c -> String.valueOf(c.type())))
                    .forEach(c -> appendComponent(lines, c, ops, LineStyle.NORMAL));
        }

        return lines;
    }

    // --- Filtering helpers ---

    private static boolean isUncommonComponent(TypedDataComponent<?> component) {
        return !COMMON_ITEM_COMPONENTS.has(component.type()) ||
                !Objects.equals(COMMON_ITEM_COMPONENTS.get(component.type()), component.value());
    }

    private static @NonNull DynamicOps<Tag> createOps() {
        RegistryAccess registryAccess = Minecraft.getInstance().level != null
                ? Minecraft.getInstance().level.registryAccess()
                : null;
        return registryAccess != null
                ? registryAccess.createSerializationContext(NbtOps.INSTANCE)
                : NbtOps.INSTANCE;
    }

    // --- Component processing ---

    /**
     * Data Component を NBT にエンコードしてツールチップ行として追加する。
     */
    private static <T> void appendComponent(List<Component> lines, TypedDataComponent<T> component, DynamicOps<Tag> ops, LineStyle style) {
        DataComponentType<T> type = component.type();
        T value = component.value();

        Identifier typeId = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
        if (typeId == null) return;
        String keyLabel = typeId.toShortString() + ": ";

        Codec<T> codec = type.codec();
        if (codec == null) {
            addLine(lines, "", keyLabel, "[Unserializable]", style);
            return;
        }

        codec.encodeStart(ops, value)
                .ifSuccess(tag -> appendTagLines(lines, tag, keyLabel, 0, false, style))
                .ifError(error -> addLine(lines, "", keyLabel, "[Error: " + error.message() + "]", style));
    }

    /**
     * removed な Data Component（値なし）を1行で追加する。
     */
    private static void appendRemovedComponent(List<Component> lines, DataComponentType<?> type, LineStyle style) {
        Identifier typeId = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
        if (typeId == null) return;
        addLine(lines, "", typeId.toShortString() + ":", "", style);
    }

    // --- NBT tag formatting ---

    private static final String LIST_ITEM_FIRST_PREFIX = "- ";
    private static final String LIST_ITEM_CONT_PREFIX  = "  ";

    /**
     * NBT タグをツールチップ行として再帰的に追加する。
     *
     * @param prefix    このノードの前に表示するラベル/キー文字列
     * @param depth     インデント深さ（2スペース単位）
     * @param asListItem このノードが ListTag の要素として呼ばれているとき true。
     *                   prefix がキー名ではなく箇条書き記号（"- " / "  "）であることを示す。
     * @param style     このノードが生成する全行に適用するスタイル
     */
    private static void appendTagLines(List<Component> lines, Tag tag, String prefix, int depth, boolean asListItem, LineStyle style) {
        String indent = "  ".repeat(depth);

        if (tag instanceof CompoundTag compound) {
            if (compound.isEmpty()) {
                String content = asListItem ? LIST_ITEM_FIRST_PREFIX + "{}" : prefix;
                addLine(lines, indent, content, "", style);
                return;
            }
            if (!asListItem) addLine(lines, indent, prefix, "", style);

            boolean first = true;
            for (String key : compound.keySet()) {
                String childPrefix = (asListItem ? (first ? LIST_ITEM_FIRST_PREFIX : LIST_ITEM_CONT_PREFIX) : "") + key + ": ";
                appendTagLines(lines, compound.get(key), childPrefix, asListItem ? depth : depth + 1, false, style);
                first = false;
            }

        } else if (tag instanceof ListTag list) {
            if (list.isEmpty()) {
                String content = asListItem ? LIST_ITEM_FIRST_PREFIX + "[]" : prefix;
                addLine(lines, indent, content, "", style);
                return;
            }
            if (!asListItem) addLine(lines, indent, prefix, "", style);

            boolean first = true;
            for (Tag element : list) {
                String childPrefix = (asListItem && !first) ? LIST_ITEM_CONT_PREFIX : LIST_ITEM_FIRST_PREFIX;
                appendTagLines(lines, element, childPrefix, asListItem ? depth : depth + 1, true, style);
                first = false;
            }

        } else {
            addLine(lines, indent, prefix, tag.toString(), style);
        }
    }

    // --- Line building ---

    /**
     * 1行をスタイル付きでツールチップ行リストに追加する。
     * indent はスタイルなし、content に DARK_GRAY、value に GRAY を適用する。
     * REMOVED スタイルのとき content・value に STRIKETHROUGH を追加する。
     */
    private static void addLine(List<Component> lines, String indent, String content, String value, LineStyle style) {
        MutableComponent line = Component.literal(indent).withStyle(ChatFormatting.DARK_GRAY);

        MutableComponent contentPart = Component.literal(content).withStyle(ChatFormatting.DARK_GRAY);
        if (style == LineStyle.REMOVED) contentPart.withStyle(ChatFormatting.STRIKETHROUGH);
        line.append(contentPart);

        if (!value.isEmpty()) {
            MutableComponent valuePart = Component.literal(value).withStyle(ChatFormatting.GRAY);
            if (style == LineStyle.REMOVED) valuePart.withStyle(ChatFormatting.STRIKETHROUGH);
            line.append(valuePart);
        }

        lines.add(line);
    }
}
