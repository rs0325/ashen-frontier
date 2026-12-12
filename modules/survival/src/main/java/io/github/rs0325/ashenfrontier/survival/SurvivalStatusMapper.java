package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.terminal.TerminalStatusRegistry;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * PhysiologyUpdate から個人端末「状態」タブの表示モデルへ変換する共通マッパー（Dist非依存）。
 * 潜伏中の感染は非表示とし、未測定のK/ppm/Sv数値は扱わない。
 */
final class SurvivalStatusMapper {
    private SurvivalStatusMapper() {}

    static TerminalStatusRegistry.HealthSummary toHealthSummary(PhysiologyUpdate update) {
        List<TerminalStatusRegistry.SymptomEntry> entries = new ArrayList<>(20);
        // 基本生理13項目 (0..12)
        for (int i = 0; i < 13; i++) {
            entries.add(makeEntry(i, TerminalStatusRegistry.Category.PHYSIOLOGY, update.stage(i)));
        }
        // 曝露4主観項目 (13..16)
        for (int i = 13; i < 17; i++) {
            entries.add(makeEntry(i, TerminalStatusRegistry.Category.EXPOSURE, update.stage(i)));
        }
        // 感染3系統 (17..19): 発症中（stage > 0）のみ表示。潜伏中は非表示。
        for (int i = 17; i < 20; i++) {
            int stage = update.stage(i);
            if (stage > 0) {
                entries.add(makeEntry(i, TerminalStatusRegistry.Category.INFECTION, stage));
            }
        }
        return new TerminalStatusRegistry.HealthSummary(
                true,
                update.enabled(),
                update.pending(),
                update.corrupted(),
                update.exhausted(),
                update.unassessed(),
                update.approximate(),
                update.heavyInjury(),
                update.washed(),
                update.bandaged(),
                update.wet(),
                entries);
    }

    private static TerminalStatusRegistry.SymptomEntry makeEntry(int id, TerminalStatusRegistry.Category category, int stage) {
        Component name = Component.translatable("survival.ashen_frontier.item." + id);
        Component symptom = stage > 0
                ? Component.translatable("survival.ashen_frontier.symptom." + id,
                        Component.translatable("survival.ashen_frontier.stage." + stage))
                : name;
        Component remedy = Component.translatable("survival.ashen_frontier.remedy." + id);
        return new TerminalStatusRegistry.SymptomEntry(id, category, stage, name, symptom, remedy);
    }
}
