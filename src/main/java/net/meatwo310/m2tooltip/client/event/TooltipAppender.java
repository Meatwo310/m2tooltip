package net.meatwo310.m2tooltip.client.event;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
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

        if (flags.hasAltDown()) {
            DataComponentMap components = stack.getComponents();
            DynamicOps<Tag> ops = genOps();
            components.stream()
                    .filter(TooltipAppender::isUncommonComponent)
                    .sorted(Comparator.comparing(c -> String.valueOf(c.type())))
                    .forEach(c -> processComponent(lines, c, ops));
        } else {
            return;
        }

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

    /**
     * NBT Tag を再帰的に解析し、インデント付きでツールチップに追加する処理
     */
    private static void appendTagToTooltip(List<Component> tooltip, Tag tag, String prefix, int depth) {
        String indent = "  ".repeat(depth);

        if (tag instanceof CompoundTag compound) {
            if (prefix.equals("- ")) {
                // リストの要素が Compound の場合、最初のキーと同じ行に "- " を表示する
                if (compound.isEmpty()) {
                    tooltip.add(Component.literal(indent + "- {}").withStyle(ChatFormatting.GRAY));
                    return;
                }

                boolean first = true;
                for (String key : compound.keySet()) {
                    // 最初の要素だけ "- key: "、2つ目以降はインデントを揃えて "  key: "
                    String elementPrefix = first ? "- " + key + ": " : "  " + key + ": ";
                    appendTagToTooltip(tooltip, compound.get(key), elementPrefix, depth);
                    first = false;
                }
            } else {
                // 通常のキー (例: "CustomData: ") の場合
                tooltip.add(Component.literal(indent + prefix).withStyle(ChatFormatting.GRAY));
                if (compound.isEmpty()) return;
                for (String key : compound.keySet()) {
                    appendTagToTooltip(tooltip, compound.get(key), key + ": ", depth + 1);
                }
            }

        } else if (tag instanceof ListTag list) {
            if (prefix.equals("- ")) {
                // リストの中にさらにリストがある場合
                if (list.isEmpty()) {
                    tooltip.add(Component.literal(indent + "- []").withStyle(ChatFormatting.GRAY));
                    return;
                }
                boolean first = true;
                for (Tag value : list) {
                    String elementPrefix = first ? "- " : "  "; // 構造を維持するため
                    appendTagToTooltip(tooltip, value, elementPrefix, depth);
                    first = false;
                }
            } else {
                // 通常のキーに対するリスト
                tooltip.add(Component.literal(indent + prefix).withStyle(ChatFormatting.GRAY));
                if (list.isEmpty()) return;
                for (Tag value : list) {
                    appendTagToTooltip(tooltip, value, "- ", depth + 1);
                }
            }

        } else {
            // プリミティブな値 (String, Int, etc.)
            // tag.toString() だと文字列に引用符がつく場合があるため、用途に応じて調整してください
            tooltip.add(Component.literal(indent + prefix + tag.toString()).withStyle(ChatFormatting.GRAY));
        }
    }
}
