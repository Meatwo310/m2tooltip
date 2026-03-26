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

        if (flags.hasShiftDown()) {
            DataComponentPatch components = stack.getComponentsPatch();
            DynamicOps<Tag> ops = genOps();
            components.split().added().stream()
                    .filter(TooltipAppender::isUncommonComponent)
                    .sorted(Comparator.comparing(c -> String.valueOf(c.type())))
                    .forEach(c -> processComponent(lines, c, ops));
        } else if (flags.hasAltDown()) {
            DataComponentMap components = stack.getComponents();
            DynamicOps<Tag> ops = genOps();
            components.stream()
                    .filter(TooltipAppender::isUncommonComponent)
                    .sorted(Comparator.comparing(c -> String.valueOf(c.type())))
                    .forEach(c -> processComponent(lines, c, ops));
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
     * Data Component を NBT にエンコードする処理
     */
    private static <T> void processComponent(List<Component> tooltip, TypedDataComponent<T> typedComponent, DynamicOps<Tag> ops) {
        DataComponentType<T> type = typedComponent.type();
        T value = typedComponent.value();

        Identifier typeId = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
        if (typeId == null) return;
        String typeIdShort = typeId.toShortString();

        Codec<T> codec = type.codec();
        if (codec == null) {
            // 一時的なコンポーネント(transient)などCodecを持たない場合
            tooltip.add(Component.literal(typeIdShort + ": [Unserializable]").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }

        // Codecを使ってコンポーネントの値を NBT Tag に変換
        DataResult<Tag> result = codec.encodeStart(ops, value);
        result.ifSuccess(tag -> {
            // エンコード成功時、NBTタグを再帰的にツールチップへ追加
            appendTagToTooltip(tooltip, tag, typeIdShort + ": ", 0);
        }).ifError(error -> {
            // エンコード失敗時
            tooltip.add(Component.literal(typeIdShort + ":[Error: " + error.message() + "]").withStyle(ChatFormatting.RED));
        });
    }

    private static final String LIST_INDENT_FIRST = "- ";
    private static final String LIST_INDENT = "  ";

    private static void appendTagToTooltip(List<Component> tooltip, Tag tag, String prefix, int depth) {
        String indent = "  ".repeat(depth);
        boolean isListItem = prefix.equals(LIST_INDENT_FIRST);

        if (tag instanceof CompoundTag compound) {
            if (compound.isEmpty()) {
                addLine(tooltip, indent + (isListItem ? LIST_INDENT_FIRST + "{}" : prefix), "");
                return;
            }
            if (!isListItem) addLine(tooltip, indent + prefix, "");

            boolean first = true;
            for (String key : compound.keySet()) {
                String childPrefix = (isListItem ? (first ? LIST_INDENT_FIRST : LIST_INDENT) : "") + key + ": ";
                appendTagToTooltip(tooltip, compound.get(key), childPrefix, isListItem ? depth : depth + 1);
                first = false;
            }

        } else if (tag instanceof ListTag list) {
            if (list.isEmpty()) {
                addLine(tooltip, indent + (isListItem ? LIST_INDENT_FIRST + "[]" : prefix), "");
                return;
            }
            if (!isListItem) addLine(tooltip, indent + prefix, "");

            boolean first = true;
            for (Tag value : list) {
                String childPrefix = (isListItem && !first) ? LIST_INDENT : LIST_INDENT_FIRST;
                appendTagToTooltip(tooltip, value, childPrefix, isListItem ? depth - 1 : depth);
                first = false;
            }

        } else {
            addLine(tooltip, indent + prefix, tag.toString());
        }
    }

    /**
     * 装飾(prefix)と値(value)を分けてComponentを作成する
     */
    private static void addLine(List<Component> tooltip, String prefix, String value) {
        MutableComponent line = Component.literal(prefix).withStyle(ChatFormatting.DARK_GRAY);

        if (!value.isEmpty()) {
            line.append(Component.literal(value).withStyle(ChatFormatting.GRAY));
        }

        tooltip.add(line);
    }
}
