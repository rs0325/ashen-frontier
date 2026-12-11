package io.github.rs0325.ashenfrontier.core.terminal;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** 個人端末画面。レスポンシブ大画面枠と拡張可能な共通タブ登録構造を持つ。 */
public final class TerminalScreen extends Screen {
    private static final int OUTER_PADDING = 8;
    private static final int HEADER_HEIGHT = 18;
    private static final int TAB_HEIGHT = 20;
    private static final int COLOR_FRAME_BG = 0xEE0F141D;
    private static final int COLOR_FRAME_BORDER = 0xFF42526B;
    private static final int COLOR_HEADER_LINE = 0xFF2A3648;
    private static final int COLOR_TEXT_TITLE = 0xFFF2F6FC;
    private static final int COLOR_TEXT_HINT = 0xFF93A3BA;

    private static String lastSelectedTabId = TerminalTabs.STATUS;
    private static boolean defaultsRegistered;

    private final Map<String, TerminalTabs.TabView> views = new HashMap<>();
    private String activeTabId;
    private TerminalTabs.TabView activeView;

    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;

    public TerminalScreen() {
        this(null);
    }

    public TerminalScreen(String initialTabId) {
        super(Component.translatable("terminal.ashen_frontier.title"));
        ensureDefaultTabsRegistered();
        this.activeTabId = initialTabId != null ? initialTabId : lastSelectedTabId;
    }

    private static void ensureDefaultTabsRegistered() {
        if (defaultsRegistered) return;
        defaultsRegistered = true;
        TerminalTabs.registerIfAbsent(new TerminalTabs.TabRegistration(
                TerminalTabs.STATUS, 0,
                () -> Component.translatable("terminal.ashen_frontier.tab.status"),
                StatusTabView::new));
        TerminalTabs.registerIfAbsent(new TerminalTabs.TabRegistration(
                TerminalTabs.RESEARCH, 10,
                () -> Component.translatable("terminal.ashen_frontier.tab.research"),
                ResearchTabView::new));
        TerminalTabs.registerIfAbsent(new TerminalTabs.TabRegistration(
                TerminalTabs.MODULES, 40,
                () -> Component.translatable("terminal.ashen_frontier.tab.modules"),
                ModulesTabView::new));
    }

    /** 指定タブへ切り替えて再描画する。外部タブ連携（手引き・装備等）からも呼べる。 */
    public void selectTab(String tabId) {
        if (tabId == null) return;
        this.activeTabId = tabId;
        lastSelectedTabId = tabId;
        rebuildCurrentTab();
    }

    /** 現在表示中のタブのウィジェットを再構築する。 */
    public void rebuildCurrentTab() {
        clearWidgets();
        init();
    }

    public void refreshModules() {
        if (activeView instanceof ModulesTabView modulesView) {
            modulesView.refreshIfChanged();
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (activeView != null) {
            activeView.onTick();
        }
    }

    @Override
    protected void init() {
        ensureDefaultTabsRegistered();
        int minW = Math.min(360, Math.max(240, width - 8));
        int minH = Math.min(210, Math.max(160, height - 8));
        panelWidth = Mth.clamp(width - 24, minW, 520);
        panelHeight = Mth.clamp(height - 24, minH, 310);
        panelLeft = (width - panelWidth) / 2;
        panelTop = (height - panelHeight) / 2;

        List<TerminalTabs.TabRegistration> tabs = TerminalTabs.all();
        if (tabs.isEmpty()) return;

        TerminalTabs.TabRegistration selected = tabs.stream()
                .filter(tab -> tab.id().equals(activeTabId))
                .findFirst()
                .orElse(tabs.getFirst());
        activeTabId = selected.id();
        lastSelectedTabId = activeTabId;

        int innerX = panelLeft + OUTER_PADDING;
        int innerW = panelWidth - OUTER_PADDING * 2;
        int tabY = panelTop + OUTER_PADDING + HEADER_HEIGHT;
        int tabGap = 4;
        int tabW = Math.max(44, (innerW - tabGap * (tabs.size() - 1)) / tabs.size());

        for (int i = 0; i < tabs.size(); i++) {
            TerminalTabs.TabRegistration reg = tabs.get(i);
            int bx = innerX + i * (tabW + tabGap);
            int bw = (i == tabs.size() - 1) ? (innerX + innerW - bx) : tabW;
            Button tabBtn = Button.builder(reg.label().get(), button -> selectTab(reg.id()))
                    .bounds(bx, tabY, bw, TAB_HEIGHT).build();
            tabBtn.active = !reg.id().equals(activeTabId);
            addRenderableWidget(tabBtn);
        }

        int contentY = tabY + TAB_HEIGHT + 6;
        int contentH = Math.max(60, panelTop + panelHeight - OUTER_PADDING - contentY);
        activeView = views.computeIfAbsent(selected.id(), id -> selected.factory().apply(this));
        activeView.init(innerX, contentY, innerW, contentH, this::addRenderableWidget);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);

        // 大画面枠
        graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight, COLOR_FRAME_BG);
        graphics.hLine(panelLeft, panelLeft + panelWidth - 1, panelTop, COLOR_FRAME_BORDER);
        graphics.hLine(panelLeft, panelLeft + panelWidth - 1, panelTop + panelHeight - 1, COLOR_FRAME_BORDER);
        graphics.vLine(panelLeft, panelTop, panelTop + panelHeight - 1, COLOR_FRAME_BORDER);
        graphics.vLine(panelLeft + panelWidth - 1, panelTop, panelTop + panelHeight - 1, COLOR_FRAME_BORDER);

        // ヘッダー行
        int headerY = panelTop + OUTER_PADDING + 2;
        graphics.drawString(font, title, panelLeft + OUTER_PADDING, headerY, COLOR_TEXT_TITLE, false);
        Component closeHint = Component.translatable("terminal.ashen_frontier.close_hint");
        graphics.drawString(font, closeHint,
                panelLeft + panelWidth - OUTER_PADDING - font.width(closeHint), headerY, COLOR_TEXT_HINT, false);
        graphics.hLine(panelLeft + OUTER_PADDING, panelLeft + panelWidth - OUTER_PADDING,
                panelTop + OUTER_PADDING + HEADER_HEIGHT - 3, COLOR_HEADER_LINE);

        super.render(graphics, mouseX, mouseY, partialTick);

        if (activeView != null) {
            activeView.render(graphics, mouseX, mouseY, partialTick);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        return activeView != null && activeView.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (super.mouseDragged(mouseX, mouseY, button, dragX, dragY)) return true;
        return activeView != null && activeView.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (super.mouseReleased(mouseX, mouseY, button)) return true;
        return activeView != null && activeView.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) return true;
        return activeView != null && activeView.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (activeView != null && activeView.keyPressed(keyCode, scanCode, modifiers)) return true;
        if (TerminalClient.OPEN.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final class StatusTabView implements TerminalTabs.TabView {
        private final TerminalScreen screen;
        private int x;
        private int y;

        StatusTabView(TerminalScreen screen) {
            this.screen = screen;
        }

        @Override
        public void init(int x, int y, int width, int height, Consumer<AbstractWidget> addWidget) {
            this.x = x;
            this.y = y;
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.drawString(screen.font, Component.translatable("terminal.ashen_frontier.status.empty"),
                    x + 4, y + 6, 0xFFE2E8F0, false);
        }
    }

    private static final class ModulesTabView implements TerminalTabs.TabView {
        private final TerminalScreen screen;
        private Set<ResourceLocation> shownModules = Set.of();
        private int x;
        private int y;

        ModulesTabView(TerminalScreen screen) {
            this.screen = screen;
        }

        @Override
        public void init(int x, int y, int width, int height, Consumer<AbstractWidget> addWidget) {
            this.x = x;
            this.y = y;
            this.shownModules = TerminalModulesUpdate.installedModules();
            int row = 0;
            for (var module : TerminalModules.all().values()) {
                int rowY = y + row++ * 24;
                boolean installed = TerminalModulesUpdate.isInstalled(module.id());
                Component action = Component.translatable(installed ? "terminal.ashen_frontier.remove"
                        : "terminal.ashen_frontier.insert");
                Component label = Component.literal(module.id().toString() + ": ").append(action);
                addWidget.accept(Button.builder(label, button ->
                        PacketDistributor.sendToServer(new TerminalModuleAction(module.id(), !installed)))
                        .bounds(x, rowY, Math.min(340, width), 20).build());
            }
        }

        @Override
        public void onTick() {
            refreshIfChanged();
        }

        void refreshIfChanged() {
            Set<ResourceLocation> current = TerminalModulesUpdate.installedModules();
            if (!shownModules.equals(current)) {
                shownModules = current;
                screen.rebuildCurrentTab();
            }
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            if (TerminalModules.all().isEmpty()) {
                graphics.drawString(screen.font, Component.translatable("terminal.ashen_frontier.modules.empty"),
                        x + 4, y + 6, 0xFFE2E8F0, false);
            }
        }
    }
}
