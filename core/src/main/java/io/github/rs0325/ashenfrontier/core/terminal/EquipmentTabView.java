package io.github.rs0325.ashenfrontier.core.terminal;

import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProfile;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProtection;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentWear;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipment;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipmentAction;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 個人端末「装備」タブの実装。
 * 5部位（頭・胴・脚・足・手）の装着品・摩耗状態一覧、サーバー権威パケットによる手スロット着脱ボタン、
 * および全身合計防護サマリと非防護注意を2ペイン構成で表示する。
 */
final class EquipmentTabView implements TerminalTabs.TabView {
    private static final int COLOR_PANE_BG = 0xFF141B26;
    private static final int COLOR_PANE_BORDER = 0xFF2D3B50;
    private static final int COLOR_CARD_BG = 0xFF1A2433;
    private static final int COLOR_CARD_HOVER = 0xFF1F2B3D;
    private static final int COLOR_CARD_BORDER = 0xFF334763;
    private static final int COLOR_ICON_BG = 0xFF101620;
    private static final int COLOR_SECTION = 0xFF66CCFF;
    private static final int COLOR_TEXT = 0xFFE6EDF7;
    private static final int COLOR_MUTED = 0xFF9AA8BC;
    private static final int COLOR_OK = 0xFF5CCC70;
    private static final int COLOR_WARN = 0xFFE5B84B;
    private static final int COLOR_WORSE = 0xFFEA8A3C;
    private static final int COLOR_DANGER = 0xFFE05252;
    private static final int COLOR_INFO = 0xFF6FA8DC;

    private static final int CARD_HEIGHT = 28;
    private static final int CARD_GAP = 3;
    private static final int HAND_PANEL_HEIGHT = 44;
    private static final int FEEDBACK_DURATION_TICKS = 80;

    private static final EquipmentProfile.Slot[] ORDERED_SLOTS = {
            EquipmentProfile.Slot.HEAD,
            EquipmentProfile.Slot.CHEST,
            EquipmentProfile.Slot.LEGS,
            EquipmentProfile.Slot.FEET,
            EquipmentProfile.Slot.HANDS
    };

    private record HandCandidate(int inventorySlot, ItemStack stack) {}

    private final TerminalScreen screen;
    private int leftX;
    private int leftY;
    private int leftW;
    private int leftH;
    private int listH;
    private int handPanelY;
    private int rightX;
    private int rightY;
    private int rightW;
    private int rightH;

    private double leftScroll;
    private double rightScroll;
    private int leftContentHeight;
    private int rightContentHeight;

    private int selectedCandidateIndex;
    private List<HandCandidate> candidates = List.of();
    private String lastFingerprint = "";
    private Component handFeedback;
    private int handFeedbackTicks;

    EquipmentTabView(TerminalScreen screen) {
        this.screen = screen;
    }

    @Override
    public void init(int x, int y, int width, int height, Consumer<AbstractWidget> addWidget) {
        int gap = 6;
        int usableW = Math.max(0, width - gap);
        this.leftW = Math.max(1, (int) Math.round(usableW * 0.54));
        this.rightW = Math.max(0, usableW - this.leftW);
        this.leftX = x;
        this.leftY = y;
        this.leftH = Math.max(80, height);
        this.handPanelY = leftY + leftH - HAND_PANEL_HEIGHT;
        this.listH = Math.max(24, leftH - HAND_PANEL_HEIGHT - 4);
        this.rightX = x + leftW + gap;
        this.rightY = y;
        this.rightH = this.leftH;

        Player player = screen.getMinecraft().player;
        this.candidates = player != null ? collectHandCandidates(player) : List.of();
        if (candidates.isEmpty()) {
            selectedCandidateIndex = 0;
        } else {
            selectedCandidateIndex = Math.floorMod(selectedCandidateIndex, candidates.size());
        }
        this.lastFingerprint = player != null ? buildFingerprint(player, candidates) : "";

        if (player == null) return;
        ItemStack wornHand = HandEquipment.get(player);
        boolean hasWorn = !wornHand.isEmpty();
        boolean hasCandidate = !candidates.isEmpty();

        int btnY = handPanelY + 21;
        int btnH = 18;
        int pad = 5;
        int availW = leftW - pad * 2;
        int cursorX = leftX + pad;

        if (hasCandidate && hasWorn) {
            boolean multi = candidates.size() > 1;
            int cycleW = multi ? 20 : 0;
            int gapCount = multi ? 2 : 1;
            int eachW = Math.max(36, (availW - cycleW - gapCount * 3) / 2);
            int swapW = eachW;
            int unequipW = Math.max(36, availW - swapW - cycleW - gapCount * 3);

            HandCandidate selected = candidates.get(selectedCandidateIndex);
            addWidget.accept(Button.builder(
                    Component.translatable("terminal.ashen_frontier.equipment.hand.swap"),
                    btn -> sendEquipOrSwap(player, selected))
                    .bounds(cursorX, btnY, swapW, btnH).build());
            cursorX += swapW + 3;

            if (multi) {
                addWidget.accept(Button.builder(Component.literal(">"), btn -> {
                    selectedCandidateIndex = (selectedCandidateIndex + 1) % candidates.size();
                    clearFeedback();
                    screen.rebuildCurrentTab();
                }).bounds(cursorX, btnY, cycleW, btnH).build());
                cursorX += cycleW + 3;
            }

            addWidget.accept(Button.builder(
                    Component.translatable("terminal.ashen_frontier.equipment.hand.unequip"),
                    btn -> sendUnequip(player))
                    .bounds(cursorX, btnY, unequipW, btnH).build());
        } else if (hasCandidate) {
            boolean multi = candidates.size() > 1;
            int cycleW = multi ? 22 : 0;
            int equipW = multi ? Math.max(48, availW - cycleW - 3) : availW;
            HandCandidate selected = candidates.get(selectedCandidateIndex);
            addWidget.accept(Button.builder(
                    Component.translatable("terminal.ashen_frontier.equipment.hand.equip"),
                    btn -> sendEquipOrSwap(player, selected))
                    .bounds(cursorX, btnY, equipW, btnH).build());
            if (multi) {
                addWidget.accept(Button.builder(Component.literal(">"), btn -> {
                    selectedCandidateIndex = (selectedCandidateIndex + 1) % candidates.size();
                    clearFeedback();
                    screen.rebuildCurrentTab();
                }).bounds(cursorX + equipW + 3, btnY, cycleW, btnH).build());
            }
        } else if (hasWorn) {
            addWidget.accept(Button.builder(
                    Component.translatable("terminal.ashen_frontier.equipment.hand.unequip"),
                    btn -> sendUnequip(player))
                    .bounds(cursorX, btnY, availW, btnH).build());
        }
    }

    private void sendEquipOrSwap(Player player, HandCandidate selected) {
        if (selected.stack().getCount() > 1 && !HandEquipment.get(player).isEmpty()
                && player.getInventory().getFreeSlot() < 0) {
            showFullFeedback();
        } else {
            clearFeedback();
        }
        PacketDistributor.sendToServer(new HandEquipmentAction(selected.inventorySlot()));
    }

    private void sendUnequip(Player player) {
        if (player.getInventory().getFreeSlot() < 0) {
            showFullFeedback();
        } else {
            clearFeedback();
        }
        PacketDistributor.sendToServer(new HandEquipmentAction(HandEquipmentAction.UNEQUIP_SLOT));
    }

    private void showFullFeedback() {
        this.handFeedback = Component.translatable("terminal.ashen_frontier.equipment.hand_full");
        this.handFeedbackTicks = FEEDBACK_DURATION_TICKS;
    }

    private void clearFeedback() {
        this.handFeedback = null;
        this.handFeedbackTicks = 0;
    }

    @Override
    public void onTick() {
        if (handFeedbackTicks > 0) {
            handFeedbackTicks--;
            if (handFeedbackTicks == 0) {
                handFeedback = null;
            }
        }
        Player player = screen.getMinecraft().player;
        if (player == null) return;
        List<HandCandidate> currentCandidates = collectHandCandidates(player);
        String fingerprint = buildFingerprint(player, currentCandidates);
        if (!fingerprint.equals(lastFingerprint)) {
            clearFeedback();
            screen.rebuildCurrentTab();
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(leftX, leftY, leftX + leftW, leftY + leftH, COLOR_PANE_BG);
        TerminalUiHelper.drawBorder(graphics, leftX, leftY, leftW, leftH, COLOR_PANE_BORDER);
        graphics.hLine(leftX + 1, leftX + leftW - 2, handPanelY, COLOR_PANE_BORDER);

        graphics.fill(rightX, rightY, rightX + rightW, rightY + rightH, COLOR_PANE_BG);
        TerminalUiHelper.drawBorder(graphics, rightX, rightY, rightW, rightH, COLOR_PANE_BORDER);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        Font font = screen.getMinecraft().font;
        Player player = screen.getMinecraft().player;
        if (player == null) return;

        ItemStack hoveredStack = renderLeftPane(graphics, font, player, mouseX, mouseY);
        renderHandFooter(graphics, font, player);
        renderRightPane(graphics, font, player);

        if (!hoveredStack.isEmpty()) {
            graphics.renderTooltip(font, hoveredStack, mouseX, mouseY);
        }
    }

    private ItemStack renderLeftPane(GuiGraphics graphics, Font font, Player player, int mouseX, int mouseY) {
        int innerX = leftX + 4;
        int innerW = leftW - 12;
        int clipTop = leftY + 4;
        int clipBottom = leftY + listH;
        int visibleH = Math.max(1, clipBottom - clipTop);

        int maxScroll = Math.max(0, leftContentHeight - visibleH);
        leftScroll = Mth.clamp(leftScroll, 0, maxScroll);

        ItemStack hoveredStack = ItemStack.EMPTY;
        graphics.enableScissor(leftX + 1, clipTop, leftX + leftW - 1, clipBottom);
        int cy = clipTop - (int) leftScroll;

        graphics.drawString(font, Component.translatable("terminal.ashen_frontier.equipment.section.slots"),
                innerX + 2, cy, COLOR_SECTION, false);
        cy += 12;

        for (EquipmentProfile.Slot slot : ORDERED_SLOTS) {
            ItemStack stack = stackForSlot(player, slot);
            int rowY = cy;
            boolean inView = rowY + CARD_HEIGHT >= clipTop && rowY <= clipBottom;
            boolean hovered = inView && mouseX >= innerX && mouseX < innerX + innerW
                    && mouseY >= Math.max(rowY, clipTop) && mouseY < Math.min(rowY + CARD_HEIGHT, clipBottom);
            if (inView) {
                graphics.fill(innerX, rowY, innerX + innerW, rowY + CARD_HEIGHT,
                        hovered ? COLOR_CARD_HOVER : COLOR_CARD_BG);
                int borderColor = cardBorderColor(stack, slot);
                TerminalUiHelper.drawBorder(graphics, innerX, rowY, innerW, CARD_HEIGHT, borderColor);

                // アイテムアイコン枠
                int iconX = innerX + 4;
                int iconY = rowY + 6;
                graphics.fill(iconX - 1, iconY - 1, iconX + 17, iconY + 17, COLOR_ICON_BG);
                if (!stack.isEmpty()) {
                    graphics.renderItem(stack, iconX, iconY);
                    if (hovered) {
                        hoveredStack = stack;
                    }
                } else {
                    TerminalUiHelper.drawBorder(graphics, iconX - 1, iconY - 1, 18, 18, COLOR_PANE_BORDER);
                }

                // 1行目: [部位] アイテム名
                int textX = iconX + 21;
                int textW = Math.max(24, innerX + innerW - textX - 4);
                Component slotLabel = Component.translatable("equipment_slot.ashen_frontier." + slot.getSerializedName());
                String nameText = stack.isEmpty()
                        ? Component.translatable("terminal.ashen_frontier.equipment.empty").getString()
                        : stack.getHoverName().getString();
                String headerLine = "[" + slotLabel.getString() + "] " + nameText;
                graphics.drawString(font, TerminalUiHelper.ellipsize(font, headerLine, textW),
                        textX, rowY + 4, stack.isEmpty() ? COLOR_MUTED : COLOR_TEXT, false);

                // 2行目: 摩耗状態・劣化段階
                StatusText status = wearStatus(stack, slot);
                graphics.drawString(font, TerminalUiHelper.ellipsize(font, status.text().getString(), textW),
                        textX, rowY + 15, status.color(), false);
            }
            cy += CARD_HEIGHT + CARD_GAP;
        }

        leftContentHeight = Math.max(0, cy - (clipTop - (int) leftScroll) + 2);
        graphics.disableScissor();
        TerminalUiHelper.drawScrollbar(graphics, leftX + leftW - 5, clipTop, visibleH, leftContentHeight, leftScroll);
        return hoveredStack;
    }

    private void renderHandFooter(GuiGraphics graphics, Font font, Player player) {
        int tx = leftX + 5;
        int tw = leftW - 10;
        int ty = handPanelY + 5;
        if (handFeedback != null) {
            graphics.drawString(font, TerminalUiHelper.ellipsize(font, handFeedback.getString(), tw),
                    tx, ty, COLOR_DANGER, false);
        } else if (!candidates.isEmpty()) {
            HandCandidate selected = candidates.get(Math.floorMod(selectedCandidateIndex, candidates.size()));
            Component header = candidates.size() > 1
                    ? Component.translatable("terminal.ashen_frontier.equipment.hand.candidate_multi",
                            selectedCandidateIndex + 1, candidates.size(), selected.stack().getHoverName())
                    : Component.translatable("terminal.ashen_frontier.equipment.hand.candidate",
                            selected.stack().getHoverName());
            graphics.drawString(font, TerminalUiHelper.ellipsize(font, header.getString(), tw),
                    tx, ty, COLOR_INFO, false);
        } else if (!HandEquipment.get(player).isEmpty()) {
            graphics.drawString(font, TerminalUiHelper.ellipsize(font,
                            Component.translatable("terminal.ashen_frontier.equipment.hand.equipped_hint").getString(), tw),
                    tx, ty, COLOR_MUTED, false);
        } else {
            graphics.drawString(font, TerminalUiHelper.ellipsize(font,
                            Component.translatable("terminal.ashen_frontier.equipment.hand.none_title").getString(), tw),
                    tx, ty, COLOR_MUTED, false);
            graphics.drawString(font, TerminalUiHelper.ellipsize(font,
                            Component.translatable("terminal.ashen_frontier.equipment.hand.none_hint").getString(), tw),
                    tx, handPanelY + 23, COLOR_MUTED, false);
        }
    }

    private void renderRightPane(GuiGraphics graphics, Font font, Player player) {
        int innerX = rightX + 6;
        int innerW = rightW - 14;
        int clipTop = rightY + 4;
        int clipBottom = rightY + rightH - 4;
        int visibleH = Math.max(1, clipBottom - clipTop);

        int maxScroll = Math.max(0, rightContentHeight - visibleH);
        rightScroll = Mth.clamp(rightScroll, 0, maxScroll);

        EquipmentProtection protection = EquipmentProtection.fromPlayer(player);
        TerminalStatusRegistry.HealthSummary health = TerminalStatusRegistry.health();

        graphics.enableScissor(rightX + 1, clipTop, rightX + rightW - 1, clipBottom);
        int cy = clipTop - (int) rightScroll;

        graphics.drawString(font, Component.translatable("terminal.ashen_frontier.equipment.section.summary"),
                innerX, cy, COLOR_SECTION, false);
        cy += 12;

        if (health.available() && !health.enabled()) {
            cy = TerminalUiHelper.drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.equipment.physiology_disabled"),
                    innerX, cy, innerW, COLOR_WARN);
            cy += 2;
        }

        if (health.available() && health.wet()) {
            cy = TerminalUiHelper.drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.equipment.wet_warning"),
                    innerX, cy, innerW, COLOR_WORSE);
            cy += 2;
        }

        // 全身合計断熱（常着 1.00 clo を含む）
        double totalClo = protection.totalClo(false);
        double totalR = protection.dryThermalResistance(false);
        cy = TerminalUiHelper.drawWrapped(graphics, font,
                Component.translatable("terminal.ashen_frontier.equipment.summary.thermal",
                        String.format(Locale.ROOT, "%.2f", totalClo),
                        String.format(Locale.ROOT, "%.3f", totalR)),
                innerX, cy, innerW, COLOR_TEXT);
        cy = TerminalUiHelper.drawWrapped(graphics, font,
                Component.translatable("terminal.ashen_frontier.equipment.summary.base_clo_note"),
                innerX + 2, cy, innerW - 2, COLOR_MUTED);

        double imEff = protection.effectiveVaporPermeability(false);
        int imColor = imEff < 0.40 ? COLOR_WARN : COLOR_MUTED;
        cy = TerminalUiHelper.drawWrapped(graphics, font,
                Component.translatable(imEff < 0.40
                                ? "terminal.ashen_frontier.equipment.summary.vapor_low"
                                : "terminal.ashen_frontier.equipment.summary.vapor",
                        String.format(Locale.ROOT, "%.2f", imEff)),
                innerX + 2, cy, innerW - 2, imColor);

        if (!health.available() || !health.wet()) {
            cy = TerminalUiHelper.drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.equipment.wet_note"),
                    innerX + 2, cy, innerW - 2, COLOR_MUTED);
        }

        cy += 4;
        graphics.hLine(innerX, innerX + innerW, cy, COLOR_PANE_BORDER);
        cy += 5;

        // 有効軽減率（摩耗段階・上限クランプ適用済み）
        cy = drawStatLine(graphics, font, innerX, cy, innerW,
                "terminal.ashen_frontier.equipment.summary.rain", percent(protection.rainReduction()),
                protection.rainReduction() > 0.0 ? COLOR_INFO : COLOR_MUTED);
        cy = drawStatLine(graphics, font, innerX, cy, innerW,
                "terminal.ashen_frontier.equipment.summary.solar", percent(protection.solarReduction()),
                protection.solarReduction() > 0.0 ? COLOR_WARN : COLOR_MUTED);
        cy = drawStatLine(graphics, font, innerX, cy, innerW,
                "terminal.ashen_frontier.equipment.summary.dust", percent(protection.dustReduction()),
                protection.dustReduction() > 0.0 ? COLOR_OK : COLOR_MUTED);
        cy = drawStatLine(graphics, font, innerX, cy, innerW,
                "terminal.ashen_frontier.equipment.summary.cut", percent(protection.cutReduction()),
                protection.cutReduction() > 0.0 ? COLOR_TEXT : COLOR_MUTED);
        cy = drawStatLine(graphics, font, innerX, cy, innerW,
                "terminal.ashen_frontier.equipment.summary.hand_contact", percent(protection.handContactReduction()),
                protection.handContactReduction() > 0.0 ? COLOR_OK : COLOR_MUTED);

        if (protection.fallReduction() > 0.0) {
            cy = TerminalUiHelper.drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.equipment.summary.fall",
                            percent(protection.fallReduction()),
                            String.format(Locale.ROOT, "%.1f", protection.fallMaxReductionHp())),
                    innerX, cy, innerW, COLOR_TEXT);
        }
        if (protection.woundBarrier() > 0.0) {
            cy = drawStatLine(graphics, font, innerX, cy, innerW,
                    "terminal.ashen_frontier.equipment.summary.wound", percent(protection.woundBarrier()), COLOR_OK);
        }
        if (protection.biteReduction() > 0.0) {
            cy = drawStatLine(graphics, font, innerX, cy, innerW,
                    "terminal.ashen_frontier.equipment.summary.bite", percent(protection.biteReduction()), COLOR_OK);
        }

        cy += 4;
        graphics.hLine(innerX, innerX + innerW, cy, COLOR_PANE_BORDER);
        cy += 5;

        // 非防護注意（CO / CO2 / 酸素不足 / 外部ガンマ線は厳密に0%）
        graphics.drawString(font, Component.translatable("terminal.ashen_frontier.equipment.section.unprotected"),
                innerX, cy, COLOR_WARN, false);
        cy += 11;
        cy = TerminalUiHelper.drawWrapped(graphics, font,
                Component.translatable("terminal.ashen_frontier.equipment.unprotected_warning"),
                innerX, cy, innerW, COLOR_WARN);
        cy += 2;
        cy = TerminalUiHelper.drawWrapped(graphics, font,
                Component.translatable("terminal.ashen_frontier.equipment.unmeasured_note"),
                innerX, cy, innerW, COLOR_MUTED);

        rightContentHeight = Math.max(0, cy - (clipTop - (int) rightScroll) + 4);
        graphics.disableScissor();
        TerminalUiHelper.drawScrollbar(graphics, rightX + rightW - 5, clipTop, visibleH, rightContentHeight, rightScroll);
    }

    private static int drawStatLine(GuiGraphics graphics, Font font, int x, int y, int width,
                                    String key, int pct, int color) {
        return TerminalUiHelper.drawWrapped(graphics, font, Component.translatable(key, pct), x, y, width, color);
    }

    private record StatusText(Component text, int color) {}

    private static StatusText wearStatus(ItemStack stack, EquipmentProfile.Slot expectedSlot) {
        if (stack.isEmpty()) {
            return new StatusText(Component.translatable("terminal.ashen_frontier.equipment.slot_empty_hint"), COLOR_MUTED);
        }
        var profile = EquipmentProfile.get(stack).filter(p -> p.slot() == expectedSlot);
        if (profile.isEmpty()) {
            return new StatusText(Component.translatable("terminal.ashen_frontier.equipment.unsupported"), COLOR_MUTED);
        }
        ItemProperties.Wear wear = stack.get(ItemProperties.WEAR);
        if (wear == null) {
            return new StatusText(Component.translatable("terminal.ashen_frontier.equipment.stage.intact_no_wear"), COLOR_OK);
        }
        String val = String.format(Locale.ROOT, "%.0f", wear.value());
        String max = String.format(Locale.ROOT, "%.0f", wear.maximum());
        return switch (EquipmentWear.stage(wear)) {
            case INTACT -> new StatusText(Component.translatable("terminal.ashen_frontier.equipment.wear.intact", val, max), COLOR_OK);
            case WORN -> new StatusText(Component.translatable("terminal.ashen_frontier.equipment.wear.worn", val, max), COLOR_WARN);
            case BROKEN -> new StatusText(Component.translatable("terminal.ashen_frontier.equipment.wear.broken", val, max), COLOR_DANGER);
        };
    }

    private static int cardBorderColor(ItemStack stack, EquipmentProfile.Slot expectedSlot) {
        if (stack.isEmpty()) return COLOR_CARD_BORDER;
        var profile = EquipmentProfile.get(stack).filter(p -> p.slot() == expectedSlot);
        if (profile.isEmpty()) return COLOR_CARD_BORDER;
        return switch (EquipmentWear.stage(stack.get(ItemProperties.WEAR))) {
            case INTACT -> COLOR_CARD_BORDER;
            case WORN -> COLOR_WARN;
            case BROKEN -> COLOR_DANGER;
        };
    }

    private static ItemStack stackForSlot(Player player, EquipmentProfile.Slot slot) {
        if (slot == EquipmentProfile.Slot.HANDS) {
            return HandEquipment.get(player);
        }
        EquipmentSlot vanilla = slot.vanillaSlot().orElseThrow();
        return player.getItemBySlot(vanilla);
    }

    private static List<HandCandidate> collectHandCandidates(Player player) {
        List<HandCandidate> found = new ArrayList<>();
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.items.size(); i++) {
            ItemStack stack = inventory.items.get(i);
            if (!stack.isEmpty()
                    && EquipmentProfile.get(stack).filter(p -> p.slot() == EquipmentProfile.Slot.HANDS).isPresent()) {
                found.add(new HandCandidate(i, stack));
            }
        }
        ItemStack offhand = inventory.getItem(Inventory.SLOT_OFFHAND);
        if (!offhand.isEmpty()
                && EquipmentProfile.get(offhand).filter(p -> p.slot() == EquipmentProfile.Slot.HANDS).isPresent()) {
            found.add(new HandCandidate(Inventory.SLOT_OFFHAND, offhand));
        }
        return found;
    }

    /** ボタン構成に影響するHANDS装着状態とインベントリ手袋候補のみを比較し、他部位摩耗での不要再構築を防ぐ。 */
    private static String buildFingerprint(Player player, List<HandCandidate> candidates) {
        StringBuilder sb = new StringBuilder(64);
        appendItemId(sb, HandEquipment.get(player));
        sb.append('|');
        for (HandCandidate candidate : candidates) {
            sb.append(candidate.inventorySlot()).append(':');
            appendItemId(sb, candidate.stack());
            sb.append('x').append(candidate.stack().getCount()).append(',');
        }
        return sb.toString();
    }

    private static void appendItemId(StringBuilder sb, ItemStack stack) {
        if (stack.isEmpty()) {
            sb.append('-');
            return;
        }
        sb.append(stack.getItem().builtInRegistryHolder().key().location());
    }

    private static int percent(double fraction) {
        return (int) Math.round(fraction * 100.0);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        double delta = -scrollY * 18.0;
        if (mouseX >= leftX && mouseX < leftX + leftW && mouseY >= leftY && mouseY < leftY + listH) {
            leftScroll = Mth.clamp(leftScroll + delta, 0, Math.max(0, leftContentHeight - listH + 4));
            return true;
        }
        if (mouseX >= rightX && mouseX < rightX + rightW && mouseY >= rightY && mouseY < rightY + rightH) {
            rightScroll = Mth.clamp(rightScroll + delta, 0, Math.max(0, rightContentHeight - (rightH - 8)));
            return true;
        }
        return false;
    }
}
