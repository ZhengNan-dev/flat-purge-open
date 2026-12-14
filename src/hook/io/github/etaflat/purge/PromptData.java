package io.github.etaflat.purge;

/**
 * 极简兜底提示词（仅在外部 prompt-core.md 不可用时回落使用）。
 */
public final class PromptData {

    private PromptData() {}

    public static final String TEXT =
            "请围绕用户当前任务给出结构清晰、步骤完整、可直接执行的专业回复，并保持多轮上下文连贯。";
}
