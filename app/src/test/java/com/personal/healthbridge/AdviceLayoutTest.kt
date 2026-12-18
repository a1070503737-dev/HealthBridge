package com.personal.healthbridge

import org.junit.Assert.*
import org.junit.Test

class AdviceLayoutTest {
    private val three = "运动｜散步 20 分钟\n饮食｜一份蔬菜\n恢复｜早点休息"

    @Test fun savedProseKeepsConditionalWarningAboveActionCards() {
        val old = """$three

观察与局限
风险与应对：某个采样值偏低，均值为 97.4%；单点可能受伪差影响，但若复测仍低或不适，请寻求专业评估，紧急症状及时急救。昨天步行 4.5 公里。没有摄入记录，不能推算热量缺口。

下一次运动
快走 20–30 分钟。替代方案为慢走 10 分钟。

下一餐与补水
午餐可选鱼肉和蔬菜。随餐饮水。"""
        val parts = adviceLayout(old).blocks
        assertEquals(listOf(Topic.CAUTION,Topic.MOVE,Topic.FOOD,Topic.REST,Topic.EVIDENCE),parts.map { it.topic })
        assertEquals("某个采样值偏低，均值为 97.4%；单点可能受伪差影响，但若复测仍低或不适，请寻求专业评估，紧急症状及时急救。",
            parts.first().lines.single())
        assertEquals("散步 20 分钟", parts[1].summary)
        assertEquals(2,parts[1].lines.size)
        assertEquals(listOf("午餐可选鱼肉和蔬菜。","随餐饮水。"),parts[2].lines)
        assertEquals(listOf("昨天步行 4.5 公里。","没有摄入记录，不能推算热量缺口。"),parts.last().lines)
    }

    @Test fun supportsShortTemplateAndIndependentSubheadings() {
        val parts = adviceLayout("$three\n安全提醒｜先确认身体状况。\n下一次运动：轻松步行。\n下一餐与补水｜温水。\n恢复与作息\n睡前放松。\n观察与局限\n数据有限。").blocks
        assertEquals("先确认身体状况。",parts.first().lines.single())
        assertEquals("温水。",parts.single { it.topic == Topic.FOOD }.lines.single())
        assertEquals("睡前放松。",parts.single { it.topic == Topic.REST }.lines.single())
        assertEquals("数据有限。",parts.last().lines.single())
    }

    @Test fun decimalAtStartOfOriginalLineIsNotAListNumber() {
        val parts = adviceLayout("1. 下一次运动\n1.5 公里即可。").blocks
        assertEquals(Topic.MOVE,parts.single().topic)
        assertEquals("1.5 公里即可。",parts.single().lines.single())
    }

    @Test fun shortOnlyCreatesNoInventedSections() {
        val parts = adviceLayout(three).blocks
        assertEquals(3,parts.size)
        assertTrue(parts.all { it.lines.isEmpty() })
        assertEquals("早点休息",parts.last().summary)
    }

    @Test fun compatibleWithMarkdownAndFullWidthSeparators() {
        val parts = adviceLayout("**运动**：舒缓拉伸\n- 饮食|蔬菜\n恢复:休息\n### 下一次运动\n- 不要勉强。\n【观察与局限】资料有限。").blocks
        assertEquals("舒缓拉伸",parts.first().summary)
        assertEquals("不要勉强。",parts.first().lines.single())
        assertEquals("资料有限。",parts.last().lines.single())
    }

    @Test fun plainAnswerDoesNotInventAMealOrExercise() {
        val text = "信息较少。暂时无法给出计划。"
        val part = adviceLayout(text).blocks.single()
        assertEquals(Topic.OTHER,part.topic)
        assertEquals(text,part.lines.joinToString(""))
        assertNull(part.summary)
    }

    @Test fun preservesExplicitSafetyActionWithoutExpectedHeading() {
        val parts = adviceLayout("$three\n观察与局限\n记录较少。若出现胸闷，请及时就医。").blocks
        assertEquals(Topic.CAUTION,parts.first().topic)
        assertEquals("若出现胸闷，请及时就医。",parts.first().lines.single())
        assertEquals("记录较少。",parts.last().lines.single())
    }
}
