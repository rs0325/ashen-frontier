package io.github.rs0325.ashenfrontier.core.terminal;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 個人端末「状態」タブの実装。
 * 基本生理13項目・曝露4主観項目・発症中の感染・重傷/包帯処置・判定状態（無効/確認中/未評価/近似）
 * および自製観測器の気象観測メモ（観測時刻・積算期間付き）を2ペイン構成でスクロール表示する。
 */
final class StatusTabView implements TerminalTabs.TabView {
    private static final int COLOR_PANE_BG = 0xFF141B26;
    private static final int COLOR_PANE_BORDER = 0xFF2D3B50;
    private static final int COLOR_CARD_BG = 0xFF1A2433;
    private static final int COLOR_CARD_SELECTED = 0xFF22354D;
    private static final int COLOR_CARD_BORDER = 0xFF334763;
    private static final int COLOR_SELECTED_BORDER = 0xFF66CCFF;
    private static final int COLOR_SECTION = 0xFF66CCFF;
    private static final int COLOR_TEXT = 0xFFE6EDF7;
    private static final int COLOR_MUTED = 0xFF9AA8BC;
    private static final int COLOR_OK = 0xFF5CCC70;
    private static final int COLOR_WARN = 0xFFE5B84B;
    private static final int COLOR_WORSE = 0xFFEA8A3C;
    private static final int COLOR_DANGER = 0xFFE05252;
    private static final int COLOR_INFO = 0xFF6FA8DC;
    private static final int COLOR_SCROLLBAR_TRACK = 0xFF18202C;
    private static final int COLOR_SCROLLBAR_THUMB = 0xFF4A607D;

    private static final int ROW_HEIGHT = 20;
    private static final int ROW_GAP = 3;

    private final TerminalScreen screen;
    private int x;
    private int y;
    private int width;
    private int height;

    private boolean symptomsOnly;
    private int selectedEntryId = -1;
    private double leftScroll;
    private double rightScroll;
    private int leftContentHeight;
    private int rightContentHeight;

    private int bannerY;
    private int bannerHeight;
    private int panesTop;
    private int panesH;
    private int leftX;
    private int leftY;
    private int leftW;
    private int leftH;
    private int rightX;
    private int rightY;
    private int rightW;
    private int rightH;

    private final List<RowHit> rowHits = new ArrayList<>();

    private record RowHit(int entryId, int x, int y, int w, int h) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    StatusTabView(TerminalScreen screen) {
        this.screen = screen;
    }

    @Override
    public void init(int x, int y, int width, int height, Consumer<AbstractWidget> addWidget) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;

        this.bannerY = y;
        this.bannerHeight = 28;
        this.panesTop = bannerY + bannerHeight + 4;
        this.panesH = Math.max(80, height - bannerHeight - 4);
        int gap = 6;
        this.leftW = Math.max(170, (int) ((width - gap) * 0.56));
        this.rightW = Math.max(130, width - gap - leftW);
        this.leftX = x;
        this.rightX = x + leftW + gap;

        int filterBtnH = 16;
        if (TerminalStatusRegistry.health().available()) {
            int btnW = Math.min(78, (leftW - 10) / 2);
            Button allBtn = Button.builder(Component.translatable("terminal.ashen_frontier.status.filter.all"), btn -> {
                symptomsOnly = false;
                leftScroll = 0;
                screen.rebuildCurrentTab();
            }).bounds(leftX + 4, panesTop + 4, btnW, filterBtnH).build();
            allBtn.active = symptomsOnly;
            addWidget.accept(allBtn);

            Button activeBtn = Button.builder(Component.translatable("terminal.ashen_frontier.status.filter.active"), btn -> {
                symptomsOnly = true;
                leftScroll = 0;
                screen.rebuildCurrentTab();
            }).bounds(leftX + 4 + btnW + 3, panesTop + 4, btnW, filterBtnH).build();
            activeBtn.active = !symptomsOnly;
            addWidget.accept(activeBtn);
        }

        this.leftY = panesTop + filterBtnH + 8;
        this.leftH = Math.max(56, panesH - filterBtnH - 8);
        this.rightY = panesTop;
        this.rightH = panesH;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        TerminalStatusRegistry.HealthSummary health = TerminalStatusRegistry.health();
        TerminalStatusRegistry.WeatherMemoSummary memo = TerminalStatusRegistry.weatherMemo();
        if (!health.available() && !memo.available()) return;

        // ウィジェット（フィルタボタン）の背面にバナーと左右ペインの背景・枠を描画する
        graphics.fill(x, bannerY, x + width, bannerY + bannerHeight, COLOR_PANE_BG);
        TerminalUiHelper.drawBorder(graphics, x, bannerY, width, bannerHeight, COLOR_PANE_BORDER);

        graphics.fill(leftX, panesTop, leftX + leftW, panesTop + panesH, COLOR_PANE_BG);
        TerminalUiHelper.drawBorder(graphics, leftX, panesTop, leftW, panesH, COLOR_PANE_BORDER);

        graphics.fill(rightX, rightY, rightX + rightW, rightY + rightH, COLOR_PANE_BG);
        TerminalUiHelper.drawBorder(graphics, rightX, rightY, rightW, rightH, COLOR_PANE_BORDER);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        Font font = screen.getMinecraft().font;
        TerminalStatusRegistry.HealthSummary health = TerminalStatusRegistry.health();
        TerminalStatusRegistry.WeatherMemoSummary memo = TerminalStatusRegistry.weatherMemo();

        if (!health.available() && !memo.available()) {
            graphics.drawString(font, Component.translatable("terminal.ashen_frontier.status.empty"),
                    x + 4, y + 6, COLOR_TEXT, false);
            return;
        }

        renderBannerText(graphics, font, health);
        renderLeftPane(graphics, font, health, mouseX, mouseY);
        renderRightPane(graphics, font, health, memo);
    }

    private void renderBannerText(GuiGraphics graphics, Font font, TerminalStatusRegistry.HealthSummary health) {
        int bx = x + 6;
        int by = bannerY + 4;
        Component mainNotice;
        int mainColor;
        if (!health.available()) {
            mainNotice = Component.translatable("terminal.ashen_frontier.status.health_unavailable");
            mainColor = COLOR_MUTED;
        } else if (health.corrupted()) {
            mainNotice = Component.translatable("survival.ashen_frontier.corrupted");
            mainColor = COLOR_DANGER;
        } else if (!health.enabled()) {
            mainNotice = Component.translatable("terminal.ashen_frontier.status.disabled_notice");
            mainColor = COLOR_WARN;
        } else if (health.pending()) {
            mainNotice = Component.translatable("terminal.ashen_frontier.status.pending_notice");
            mainColor = COLOR_INFO;
        } else if (health.unassessed()) {
            mainNotice = Component.translatable("survival.ashen_frontier.exposure.unassessed");
            mainColor = COLOR_WARN;
        } else {
            int maxStage = health.entries().stream().mapToInt(TerminalStatusRegistry.SymptomEntry::stage).max().orElse(0);
            if (maxStage == 0) {
                mainNotice = Component.translatable("terminal.ashen_frontier.status.no_subjective_symptoms");
                mainColor = COLOR_OK;
            } else {
                long activeCount = health.entries().stream().filter(e -> e.stage() > 0).count();
                mainNotice = Component.translatable("terminal.ashen_frontier.status.active_count", activeCount);
                mainColor = stageColor(maxStage);
            }
        }
        String trimmedMain = TerminalUiHelper.ellipsize(font, mainNotice.getString(), width - 12);
        graphics.drawString(font, trimmedMain, bx, by, mainColor, false);

        int chipX = bx;
        int chipY = bannerY + 15;
        List<Chip> chips = new ArrayList<>();
        if (health.available()) {
            if (health.approximate()) {
                chips.add(new Chip(Component.translatable("terminal.ashen_frontier.status.chip.approximate"), COLOR_INFO));
            }
            if (health.heavyInjury()) {
                chips.add(new Chip(Component.translatable("terminal.ashen_frontier.status.chip.heavy_injury"), COLOR_DANGER));
            }
            if (health.washed()) {
                chips.add(new Chip(Component.translatable("terminal.ashen_frontier.status.chip.washed"), COLOR_OK));
            }
            if (health.bandaged()) {
                chips.add(new Chip(Component.translatable("terminal.ashen_frontier.status.chip.bandaged"), COLOR_OK));
            }
            if (health.exhausted()) {
                chips.add(new Chip(Component.translatable("terminal.ashen_frontier.status.chip.exhausted"), COLOR_WORSE));
            }
        }
        if (chips.isEmpty()) {
            String note = TerminalUiHelper.ellipsize(font,
                    Component.translatable("terminal.ashen_frontier.status.unmeasured_hint").getString(), width - 12);
            graphics.drawString(font, note, chipX, chipY, COLOR_MUTED, false);
        } else {
            for (Chip chip : chips) {
                String text = "[" + chip.label.getString() + "]";
                int tw = font.width(text);
                if (chipX + tw > x + width - 6) break;
                graphics.drawString(font, text, chipX, chipY, chip.color, false);
                chipX += tw + 6;
            }
        }
    }

    private record Chip(Component label, int color) {}

    private void renderLeftPane(GuiGraphics graphics, Font font,
                                TerminalStatusRegistry.HealthSummary health, int mouseX, int mouseY) {
        rowHits.clear();
        List<TerminalStatusRegistry.SymptomEntry> entries = filteredEntries(health);
        ensureSelection(entries);

        int innerX = leftX + 4;
        int innerW = leftW - 12;
        int clipTop = leftY;
        int clipBottom = leftY + leftH - 4;
        int visibleH = Math.max(1, clipBottom - clipTop);

        int maxScroll = Math.max(0, leftContentHeight - visibleH);
        leftScroll = Mth.clamp(leftScroll, 0, maxScroll);

        graphics.enableScissor(leftX + 1, clipTop, leftX + leftW - 1, clipBottom);
        int cy = clipTop - (int) leftScroll;

        if (!health.available()) {
            cy = TerminalUiHelper.drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.status.health_unavailable"),
                    innerX + 2, cy + 4, innerW - 4, COLOR_MUTED);
        } else if (entries.isEmpty()) {
            cy = TerminalUiHelper.drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.status.no_matching_entries"),
                    innerX + 2, cy + 4, innerW - 4, COLOR_MUTED);
        } else {
            TerminalStatusRegistry.Category lastCategory = null;
            for (var entry : entries) {
                if (entry.category() != lastCategory) {
                    lastCategory = entry.category();
                    if (cy + 12 >= clipTop && cy <= clipBottom) {
                        graphics.drawString(font, categoryTitle(lastCategory), innerX + 2, cy + 2, COLOR_SECTION, false);
                    }
                    cy += 13;
                }
                int rowY = cy;
                boolean selected = entry.id() == selectedEntryId;
                boolean hovered = mouseX >= innerX && mouseX < innerX + innerW
                        && mouseY >= Math.max(rowY, clipTop) && mouseY < Math.min(rowY + ROW_HEIGHT, clipBottom);
                if (rowY + ROW_HEIGHT >= clipTop && rowY <= clipBottom) {
                    int bg = selected ? COLOR_CARD_SELECTED : (hovered ? 0xFF1F2B3D : COLOR_CARD_BG);
                    graphics.fill(innerX, rowY, innerX + innerW, rowY + ROW_HEIGHT, bg);
                    int badgeColor = entryBadgeColor(health, entry);
                    int border = selected ? COLOR_SELECTED_BORDER
                            : (entry.stage() > 0 ? stageColor(entry.stage()) : COLOR_CARD_BORDER);
                    TerminalUiHelper.drawBorder(graphics, innerX, rowY, innerW, ROW_HEIGHT, border);

                    Component badge = entryBadge(health, entry);
                    int badgeW = font.width(badge);
                    int badgeX = innerX + innerW - badgeW - 5;
                    graphics.drawString(font, badge, badgeX, rowY + 6, badgeColor, false);

                    int labelW = Math.max(24, badgeX - (innerX + 6) - 4);
                    String labelStr = entry.stage() > 0 ? entry.symptomText().getString() : entry.name().getString();
                    graphics.drawString(font, TerminalUiHelper.ellipsize(font, labelStr, labelW),
                            innerX + 6, rowY + 6, entry.stage() > 0 ? COLOR_TEXT : COLOR_MUTED, false);

                    rowHits.add(new RowHit(entry.id(), innerX, rowY, innerW, ROW_HEIGHT));
                }
                cy += ROW_HEIGHT + ROW_GAP;
            }
            if (!symptomsOnly && entries.stream().noneMatch(e -> e.category() == TerminalStatusRegistry.Category.INFECTION)) {
                if (cy + 12 >= clipTop && cy <= clipBottom) {
                    graphics.drawString(font, categoryTitle(TerminalStatusRegistry.Category.INFECTION),
                            innerX + 2, cy + 2, COLOR_SECTION, false);
                }
                cy += 13;
                if (cy + 12 >= clipTop && cy <= clipBottom) {
                    graphics.drawString(font, TerminalUiHelper.ellipsize(font,
                                    Component.translatable("terminal.ashen_frontier.status.no_active_infection").getString(),
                                    innerW - 4),
                            innerX + 4, cy + 2, COLOR_MUTED, false);
                }
                cy += 14;
            }
        }

        leftContentHeight = Math.max(0, cy - (clipTop - (int) leftScroll) + 4);
        graphics.disableScissor();
        drawScrollbar(graphics, leftX + leftW - 5, clipTop, visibleH, leftContentHeight, leftScroll);
    }

    private void renderRightPane(GuiGraphics graphics, Font font,
                                 TerminalStatusRegistry.HealthSummary health,
                                 TerminalStatusRegistry.WeatherMemoSummary memo) {
        int innerX = rightX + 6;
        int innerW = rightW - 14;
        int clipTop = rightY + 4;
        int clipBottom = rightY + rightH - 4;
        int visibleH = Math.max(1, clipBottom - clipTop);

        int maxScroll = Math.max(0, rightContentHeight - visibleH);
        rightScroll = Mth.clamp(rightScroll, 0, maxScroll);

        graphics.enableScissor(rightX + 1, clipTop, rightX + rightW - 1, clipBottom);
        int cy = clipTop - (int) rightScroll;

        // セクション1: 選択項目の対処法
        graphics.drawString(font, Component.translatable("terminal.ashen_frontier.status.section.remedy"),
                innerX, cy, COLOR_SECTION, false);
        cy += 12;

        TerminalStatusRegistry.SymptomEntry selected = findEntry(health, selectedEntryId);
        if (selected != null) {
            Component title = selected.stage() > 0 ? selected.symptomText() : selected.name();
            cy = TerminalUiHelper.drawWrapped(graphics, font, title, innerX, cy, innerW, entryBadgeColor(health, selected));
            cy += 2;
            cy = TerminalUiHelper.drawWrapped(graphics, font, selected.remedy(), innerX, cy, innerW, COLOR_TEXT);
            if (selected.id() == 12 && health.heavyInjury()) {
                cy += 2;
                cy = TerminalUiHelper.drawWrapped(graphics, font,
                        Component.translatable("terminal.ashen_frontier.status.heavy_injury_remedy"),
                        innerX, cy, innerW, COLOR_DANGER);
            }
        } else {
            cy = TerminalUiHelper.drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.status.select_hint"),
                    innerX, cy, innerW, COLOR_MUTED);
        }

        cy += 6;
        graphics.hLine(innerX, innerX + innerW, cy, COLOR_PANE_BORDER);
        cy += 6;

        // セクション2: 気象観測メモ（観測時刻・積算期間付き）
        graphics.drawString(font, Component.translatable("terminal.ashen_frontier.status.section.weather_memo"),
                innerX, cy, COLOR_SECTION, false);
        cy += 12;

        long nowTick = screen.getMinecraft().level != null ? screen.getMinecraft().level.getGameTime() : -1L;

        if (!memo.available() || (!memo.hasWind() && !memo.hasRain())) {
            cy = TerminalUiHelper.drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.status.weather_memo.empty"),
                    innerX, cy, innerW, COLOR_MUTED);
        } else {
            if (memo.hasWind()) {
                Component windLine = memo.windCalm()
                        ? Component.translatable("terminal.ashen_frontier.status.memo.wind_calm", memo.windClass())
                        : Component.translatable("terminal.ashen_frontier.status.memo.wind",
                                memo.windDirection(), memo.windAngleDeg(), memo.windClass());
                cy = TerminalUiHelper.drawWrapped(graphics, font, windLine, innerX, cy, innerW, COLOR_TEXT);
                cy = TerminalUiHelper.drawWrapped(graphics, font, formatObservedTime(memo.windTick(), nowTick),
                        innerX + 2, cy, innerW - 2, COLOR_MUTED);
                cy += 2;
            }
            if (memo.hasRain()) {
                String mm = String.format(Locale.ROOT, "%.1f", memo.rainMm());
                Component rainLine = Component.translatable("terminal.ashen_frontier.status.memo.rain",
                        mm, mm, memo.rainQuality());
                cy = TerminalUiHelper.drawWrapped(graphics, font, rainLine, innerX, cy, innerW,
                        memo.rainContaminated() ? COLOR_WARN : COLOR_TEXT);
                Component rainTime = formatRainSpan(memo.rainFromTick(), memo.rainToTick(), nowTick);
                cy = TerminalUiHelper.drawWrapped(graphics, font, rainTime, innerX + 2, cy, innerW - 2, COLOR_MUTED);
                cy += 2;
            }
            if (!memo.eventSigns().isEmpty()) {
                graphics.drawString(font, Component.translatable("terminal.ashen_frontier.status.memo.signs"),
                        innerX, cy, COLOR_MUTED, false);
                cy += 11;
                for (Component sign : memo.eventSigns()) {
                    cy = TerminalUiHelper.drawWrapped(graphics, font,
                            Component.literal("・").append(sign), innerX + 2, cy, innerW - 2, COLOR_WARN);
                }
            }
        }

        rightContentHeight = Math.max(0, cy - (clipTop - (int) rightScroll) + 4);
        graphics.disableScissor();
        drawScrollbar(graphics, rightX + rightW - 5, clipTop, visibleH, rightContentHeight, rightScroll);
    }

    private static Component formatObservedTime(long observedTick, long nowTick) {
        if (nowTick < 0L || observedTick > nowTick) {
            return Component.translatable("terminal.ashen_frontier.status.memo.time_tick", observedTick);
        }
        long elapsedSec = (nowTick - observedTick) / 20L;
        if (elapsedSec < 5L) {
            return Component.translatable("terminal.ashen_frontier.status.memo.time_just_now");
        }
        if (elapsedSec < 60L) {
            return Component.translatable("terminal.ashen_frontier.status.memo.time_seconds_ago", elapsedSec);
        }
        long minutes = elapsedSec / 60L;
        return Component.translatable("terminal.ashen_frontier.status.memo.time_minutes_ago", minutes);
    }

    private static Component formatRainSpan(long fromTick, long toTick, long nowTick) {
        double spanMin = Math.max(0L, toTick - fromTick) / 1200.0;
        String spanStr = String.format(Locale.ROOT, "%.1f", spanMin);
        return Component.translatable("terminal.ashen_frontier.status.memo.rain_span",
                spanStr, formatObservedTime(toTick, nowTick));
    }

    private List<TerminalStatusRegistry.SymptomEntry> filteredEntries(TerminalStatusRegistry.HealthSummary health) {
        if (!health.available()) return List.of();
        if (!symptomsOnly) return health.entries();
        return health.entries().stream().filter(e -> e.stage() > 0).toList();
    }

    private void ensureSelection(List<TerminalStatusRegistry.SymptomEntry> entries) {
        if (entries.isEmpty()) {
            selectedEntryId = -1;
            return;
        }
        for (var e : entries) {
            if (e.id() == selectedEntryId) return;
        }
        TerminalStatusRegistry.SymptomEntry worst = entries.getFirst();
        for (var e : entries) {
            if (e.stage() > worst.stage()) worst = e;
        }
        selectedEntryId = worst.id();
    }

    private static TerminalStatusRegistry.SymptomEntry findEntry(TerminalStatusRegistry.HealthSummary health, int id) {
        if (!health.available() || id < 0) return null;
        for (var e : health.entries()) {
            if (e.id() == id) return e;
        }
        return null;
    }

    private static Component categoryTitle(TerminalStatusRegistry.Category category) {
        return switch (category) {
            case PHYSIOLOGY -> Component.translatable("terminal.ashen_frontier.status.category.physiology");
            case EXPOSURE -> Component.translatable("terminal.ashen_frontier.status.category.exposure");
            case INFECTION -> Component.translatable("terminal.ashen_frontier.status.category.infection");
        };
    }

    private static Component entryBadge(TerminalStatusRegistry.HealthSummary health,
                                        TerminalStatusRegistry.SymptomEntry entry) {
        if (entry.stage() > 0) return stageBadge(entry.stage());
        if (health.corrupted()) return Component.translatable("terminal.ashen_frontier.status.stage.corrupted");
        if (!health.enabled()) return Component.translatable("terminal.ashen_frontier.status.stage.disabled");
        if (health.pending()) return Component.translatable("terminal.ashen_frontier.status.stage.pending");
        if (health.unassessed() && entry.category() == TerminalStatusRegistry.Category.EXPOSURE) {
            return Component.translatable("terminal.ashen_frontier.status.stage.unassessed");
        }
        return stageBadge(0);
    }

    private static int entryBadgeColor(TerminalStatusRegistry.HealthSummary health,
                                       TerminalStatusRegistry.SymptomEntry entry) {
        if (entry.stage() > 0) return stageColor(entry.stage());
        if (health.corrupted()) return COLOR_MUTED;
        if (!health.enabled()) return COLOR_WARN;
        if (health.pending()) return COLOR_INFO;
        if (health.unassessed() && entry.category() == TerminalStatusRegistry.Category.EXPOSURE) {
            return COLOR_WARN;
        }
        return COLOR_OK;
    }

    private static Component stageBadge(int stage) {
        return switch (stage) {
            case 1 -> Component.translatable("terminal.ashen_frontier.status.stage.1");
            case 2 -> Component.translatable("terminal.ashen_frontier.status.stage.2");
            case 3 -> Component.translatable("terminal.ashen_frontier.status.stage.3");
            default -> Component.translatable("terminal.ashen_frontier.status.stage.0");
        };
    }

    private static int stageColor(int stage) {
        return switch (stage) {
            case 1 -> COLOR_WARN;
            case 2 -> COLOR_WORSE;
            case 3 -> COLOR_DANGER;
            default -> COLOR_OK;
        };
    }

    private static void drawScrollbar(GuiGraphics graphics, int trackX, int trackY, int visibleH,
                                      int contentH, double scroll) {
        if (contentH <= visibleH) return;
        graphics.fill(trackX, trackY, trackX + 3, trackY + visibleH, COLOR_SCROLLBAR_TRACK);
        int thumbH = Math.max(14, (int) ((double) visibleH * visibleH / contentH));
        int maxThumbOffset = Math.max(1, visibleH - thumbH);
        int thumbY = trackY + (int) Math.round(scroll / Math.max(1, contentH - visibleH) * maxThumbOffset);
        graphics.fill(trackX, thumbY, trackX + 3, thumbY + thumbH, COLOR_SCROLLBAR_THUMB);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return false;
        if (mouseX >= leftX && mouseX < leftX + leftW && mouseY >= leftY && mouseY < leftY + leftH) {
            for (RowHit hit : rowHits) {
                if (hit.contains(mouseX, mouseY)) {
                    selectedEntryId = hit.entryId();
                    rightScroll = 0;
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        double delta = -scrollY * 14.0;
        if (mouseX >= leftX && mouseX < leftX + leftW && mouseY >= leftY && mouseY < leftY + leftH) {
            int maxScroll = Math.max(0, leftContentHeight - Math.max(1, leftH - 4));
            leftScroll = Mth.clamp(leftScroll + delta, 0, maxScroll);
            return true;
        }
        if (mouseX >= rightX && mouseX < rightX + rightW && mouseY >= rightY && mouseY < rightY + rightH) {
            int maxScroll = Math.max(0, rightContentHeight - Math.max(1, rightH - 8));
            rightScroll = Mth.clamp(rightScroll + delta, 0, maxScroll);
            return true;
        }
        return false;
    }
}
