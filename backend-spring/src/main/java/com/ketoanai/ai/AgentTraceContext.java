package com.ketoanai.ai;

import java.util.*;

/**
 * Thread-local collector capturing every Spring AI @Tool invocation and created AIProposal ID
 * during an orchestrator turn so the UI can display live Agent Trace and Inline Approval Cards.
 */
public final class AgentTraceContext {

    public record TraceItem(
            int round,
            String tool,
            String agent,
            Map<String, Object> args,
            long duration_ms,
            String summary,
            Long proposal_id
    ) {}

    private static final ThreadLocal<List<TraceItem>> TRACE_TL = ThreadLocal.withInitial(ArrayList::new);
    private static final ThreadLocal<List<Long>> PROPOSALS_TL = ThreadLocal.withInitial(ArrayList::new);

    private AgentTraceContext() {}

    public static void start() {
        TRACE_TL.set(new ArrayList<>());
        PROPOSALS_TL.set(new ArrayList<>());
    }

    public static void record(String tool, String agent, Map<String, Object> args, long durationMs, String summary, Long proposalId) {
        List<TraceItem> list = TRACE_TL.get();
        list.add(new TraceItem(list.size() + 1, tool, agent, args != null ? args : Map.of(), durationMs, summary, proposalId));
        if (proposalId != null) {
            List<Long> pIds = PROPOSALS_TL.get();
            if (!pIds.contains(proposalId)) {
                pIds.add(proposalId);
            }
        }
    }

    public static List<TraceItem> getTrace() {
        return new ArrayList<>(TRACE_TL.get());
    }

    public static List<Long> getProposalIds() {
        return new ArrayList<>(PROPOSALS_TL.get());
    }

    public static void clear() {
        TRACE_TL.remove();
        PROPOSALS_TL.remove();
    }
}
