package dev.voidcore.upgrade.queue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护自动研究的入队规则：{@link AutoResearch#plan}。
 *
 * <h2>它守的是什么</h2>
 * <p>自动研究只做一件事 —— 把「现在可买且还没买」的节点补进队列。
 * 它**不**替玩家决定买什么（那是升级树前置关系决定的），也**不**执行购买。</p>
 *
 * <p>所以这里要钉住的不是「加了什么」，而是<b>「绝不能加什么」</b>：
 * 加错了会让玩家看到队列里冒出他没想要、甚至买不了的东西。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 JUnit 与待测类。</p>
 */
class AutoResearchTest {

    @Test
    @DisplayName("正常：按候选顺序补入，最多补到上限")
    void addsInOrderUpToLimit() {
        List<String> picked = AutoResearch.plan(
                List.of("a", "b", "c", "d"),
                Set.of(),
                Set.of(),
                2,   // 队列已有 2 条
                4);  // 上限 4 → 还能补 2
        assertEquals(List.of("a", "b"), picked,
                "上限减去已有条数就是本轮可补的数量；顺序必须与候选一致，"
                        + "因为队列顺序就是玩家意图顺序（AD-15 §2.2）");
    }

    @Test
    @DisplayName("★ 已在队列里的不重复加")
    void skipsAlreadyQueued() {
        List<String> picked = AutoResearch.plan(
                List.of("a", "b", "c"),
                Set.of("a", "c"),
                Set.of(),
                0,
                8);
        assertEquals(List.of("b"), picked,
                "重复入队会让玩家在两个位置看到同一个节点，"
                        + "而且第二次入队会吃掉一个序号，让「序号差 1 就是相邻入队」这条直觉失效");
    }

    @Test
    @DisplayName("★ 永久阻塞的不加（缺配方 / 隔离 / 禁用）")
    void skipsPermanentlyBlocked() {
        List<String> picked = AutoResearch.plan(
                List.of("a", "b", "c"),
                Set.of(),
                Set.of("b"),
                0,
                8);
        assertEquals(List.of("a", "c"), picked,
                "缺配方的节点加进去只会让队列顶部永远卡着同一个买不了的东西。"
                        + "永久阻塞的判据是「什么都不改变的情况下，等下去它会不会变好」");
    }

    @Test
    @DisplayName("★ 队列已满：一个都不加")
    void refusesWhenFull() {
        assertTrue(AutoResearch.plan(
                        List.of("a", "b"), Set.of(), Set.of(), 8, 8).isEmpty(),
                "已满时必须返回空。若继续加，上限就形同虚设，"
                        + "而队列上限存在的原因是让界面可读、让玩家保留控制感");
    }

    @Test
    @DisplayName("上限 ≤ 0 时回落到默认值 8")
    void fallsBackToDefaultLimit() {
        List<String> many = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j");
        List<String> picked = AutoResearch.plan(many, Set.of(), Set.of(), 0, 0);
        assertEquals(AutoResearch.DEFAULT_MAX_QUEUE_SIZE, picked.size(),
                "传 0 或负数说明调用方不想关心上限，应当用默认值而不是「一个都不加」");
    }

    @Test
    @DisplayName("候选为空 → 什么都不加")
    void emptyCandidates() {
        assertTrue(AutoResearch.plan(List.of(), Set.of(), Set.of(), 0, 8).isEmpty());
    }

    @Test
    @DisplayName("候选里含 null / 空白：跳过，不崩")
    void skipsNullAndBlank() {
        List<String> picked = AutoResearch.plan(
                java.util.Arrays.asList("a", null, "  ", "b"),
                Set.of(),
                Set.of(),
                0,
                8);
        assertEquals(List.of("a", "b"), picked,
                "上游给脏数据不该让整轮崩掉，但也不能把空白当成一个真节点加进队列");
    }

    @Test
    @DisplayName("候选里重复的节点只取第一次出现")
    void deduplicatesCandidates() {
        List<String> picked = AutoResearch.plan(
                List.of("a", "b", "a"),
                Set.of(),
                Set.of(),
                0,
                8);
        assertEquals(List.of("a", "b"), picked);
    }

    @Test
    @DisplayName("参数为 null 抛 NPE")
    void rejectsNullArguments() {
        assertThrows(NullPointerException.class,
                () -> AutoResearch.plan(null, Set.of(), Set.of(), 0, 8));
        assertThrows(NullPointerException.class,
                () -> AutoResearch.plan(List.of(), null, Set.of(), 0, 8));
        assertThrows(NullPointerException.class,
                () -> AutoResearch.plan(List.of(), Set.of(), null, 0, 8));
    }

    @Test
    @DisplayName("★ 能力位：等级 0 = 未解锁，>0 = 已解锁")
    void abilityBit() {
        assertFalse(AutoResearch.isUnlocked(0),
                "0 级必须视为未解锁。若把「有记录」当成「已解锁」，"
                        + "玩家会在还没买的时候发现队列自己长出了内容 —— 那不是便利，是失控");
        assertFalse(AutoResearch.isUnlocked(-1), "负数（损坏存档）同样视为未解锁");
        assertTrue(AutoResearch.isUnlocked(1));
        assertTrue(AutoResearch.isUnlocked(5));
    }
}
