package com.kb.agent.rule;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CONFIG 请求的动作、关键词和通用参数规则推断器。
 */
@Service
public class ConfigActionInferencer {

    public static final List<String> AVAILABLE_ACTIONS = List.of(
            "createActivity",
            "listActivities",
            "getActivityDetail",
            "updateActivity",
            "toggleActivityStatus",
            "createCoupon",
            "configureActivityRules"
    );

    private static final Pattern FULL_REDUCTION_PATTERN =
            Pattern.compile("满\\s*(\\d+)\\s*减\\s*(\\d+)");
    private static final Pattern DISCOUNT_RATE_PATTERN =
            Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*折");
    private static final Pattern ACTIVITY_ID_PATTERN =
            Pattern.compile("(ACT[_-]?[A-Za-z0-9]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COUNT_PATTERN =
            Pattern.compile("(\\d+)\\s*张");

    public ConfigActionInference infer(String userQuery) {
        String query = userQuery == null ? "" : userQuery;
        Set<RequiredAction> actions = inferRequiredActions(query);
        Set<String> keywords = extractIntentKeywords(query);
        Map<String, Object> params = extractCommonParams(query);
        ActivityType activityType = inferActivityType(query, params);
        return new ConfigActionInference(activityType, actions, keywords, params, List.of());
    }

    public Set<String> inferRequiredActionNames(String userQuery) {
        return infer(userQuery).requiredActionNames();
    }

    public Map<String, Object> extractCommonParams(String userQuery) {
        LinkedHashMap<String, Object> params = new LinkedHashMap<>();
        String query = userQuery == null ? "" : userQuery;

        Matcher fullReduction = FULL_REDUCTION_PATTERN.matcher(query);
        if (fullReduction.find()) {
            params.put("threshold", Integer.parseInt(fullReduction.group(1)));
            params.put("discount", Integer.parseInt(fullReduction.group(2)));
        }

        Matcher discountRate = DISCOUNT_RATE_PATTERN.matcher(query);
        if (discountRate.find()) {
            double discount = Double.parseDouble(discountRate.group(1));
            params.put("discountRate", discount / 10.0);
        }

        Matcher activityId = ACTIVITY_ID_PATTERN.matcher(query);
        if (activityId.find()) {
            params.put("activityId", activityId.group(1));
        }

        Matcher count = COUNT_PATTERN.matcher(query);
        if (count.find()) {
            params.put("totalCount", Integer.parseInt(count.group(1)));
        }

        if (containsAny(query, "满减")) {
            params.put("activityType", "FULL_REDUCTION");
        } else if (containsAny(query, "折扣", "打折")) {
            params.put("activityType", "DISCOUNT");
        } else if (containsAnyIgnoreCase(query, "优惠券", "券", "COUPON")) {
            params.put("activityType", "COUPON");
        }

        if (containsAny(query, "上线", "启用", "恢复")) {
            params.put("enabled", true);
        } else if (containsAny(query, "下线", "禁用", "暂停")) {
            params.put("enabled", false);
        }

        if (!query.isBlank()) {
            params.put("originalQuery", query);
        }
        return params;
    }

    public Set<String> extractIntentKeywords(String text) {
        Set<String> keywords = new LinkedHashSet<>();
        String value = text == null ? "" : text;

        addKeywordIfPresent(value, keywords, "创建", "create");
        addKeywordIfPresent(value, keywords, "新建", "create");
        addKeywordIfPresent(value, keywords, "新增", "create");
        addKeywordIfPresent(value, keywords, "发起", "create");
        addKeywordIfPresent(value, keywords, "create", "create");

        addKeywordIfPresent(value, keywords, "满减", "full_reduction");
        if (FULL_REDUCTION_PATTERN.matcher(value).find()) {
            keywords.add("full_reduction");
        }

        addKeywordIfPresent(value, keywords, "折扣", "discount");
        addKeywordIfPresent(value, keywords, "打折", "discount");
        if (DISCOUNT_RATE_PATTERN.matcher(value).find()) {
            keywords.add("discount");
        }

        addKeywordIfPresent(value, keywords, "优惠券", "coupon");
        addKeywordIfPresent(value, keywords, "券", "coupon");
        addKeywordIfPresent(value, keywords, "coupon", "coupon");
        addKeywordIfPresent(value, keywords, "发放", "coupon");

        addKeywordIfPresent(value, keywords, "规则", "rule");
        addKeywordIfPresent(value, keywords, "门槛", "rule");
        addKeywordIfPresent(value, keywords, "优惠力度", "rule");

        addKeywordIfPresent(value, keywords, "上线", "enable");
        addKeywordIfPresent(value, keywords, "启用", "enable");
        addKeywordIfPresent(value, keywords, "恢复", "enable");

        addKeywordIfPresent(value, keywords, "下线", "disable");
        addKeywordIfPresent(value, keywords, "禁用", "disable");
        addKeywordIfPresent(value, keywords, "暂停", "disable");

        addKeywordIfPresent(value, keywords, "修改", "update");
        addKeywordIfPresent(value, keywords, "更新", "update");
        addKeywordIfPresent(value, keywords, "调整", "update");
        addKeywordIfPresent(value, keywords, "改为", "update");

        addKeywordIfPresent(value, keywords, "查询", "query");
        addKeywordIfPresent(value, keywords, "查看", "query");
        addKeywordIfPresent(value, keywords, "列出", "query");
        addKeywordIfPresent(value, keywords, "列表", "query");
        addKeywordIfPresent(value, keywords, "状态", "query");

        addKeywordIfPresent(value, keywords, "详情", "detail");
        addKeywordIfPresent(value, keywords, "明细", "detail");

        return keywords;
    }

    public boolean hasActivityId(String text) {
        return text != null && ACTIVITY_ID_PATTERN.matcher(text).find();
    }

    public ActivityType inferActivityType(String userQuery, Map<String, Object> params) {
        Object typeValue = params == null ? null : params.get("activityType");
        if (typeValue != null) {
            try {
                return ActivityType.valueOf(String.valueOf(typeValue));
            } catch (IllegalArgumentException ignored) {
                return ActivityType.UNKNOWN;
            }
        }
        String query = userQuery == null ? "" : userQuery;
        if (containsAny(query, "赠品", "买一送一", "礼品")) {
            return ActivityType.GIFT;
        }
        if (containsAny(query, "满减")) {
            return ActivityType.FULL_REDUCTION;
        }
        if (containsAny(query, "折扣", "打折") || DISCOUNT_RATE_PATTERN.matcher(query).find()) {
            return ActivityType.DISCOUNT;
        }
        if (containsAnyIgnoreCase(query, "优惠券", "券", "COUPON")) {
            return ActivityType.COUPON;
        }
        if (containsAny(query, "活动")) {
            return ActivityType.GENERAL;
        }
        return ActivityType.UNKNOWN;
    }

    private Set<RequiredAction> inferRequiredActions(String userQuery) {
        String normalized = userQuery.toLowerCase(Locale.ROOT);
        LinkedHashMap<String, RequiredAction> actions = new LinkedHashMap<>();

        if (containsAny(normalized, "创建", "新建", "新增", "发起", "create")) {
            putAction(actions, "createActivity", RequirementLevel.MUST, "用户表达了创建/新建活动意图");
        }
        if (needsRuleConfiguration(userQuery, normalized)) {
            putAction(actions, "configureActivityRules", RequirementLevel.MUST, "用户表达了规则、满减、折扣或优惠力度配置意图");
        }
        if (containsAny(normalized, "优惠券", "券", "coupon", "发放")) {
            putAction(actions, "createCoupon", RequirementLevel.MUST, "用户表达了优惠券或发券意图");
        }
        if (containsAny(normalized, "上线", "启用", "下线", "禁用", "暂停", "恢复")) {
            putAction(actions, "toggleActivityStatus", RequirementLevel.MUST, "用户表达了活动上下线状态调整意图");
        }
        if (containsAny(normalized, "查询", "查看", "列出", "列表", "状态")) {
            putAction(actions, "listActivities", RequirementLevel.SHOULD, "用户表达了查询活动列表或状态意图");
        }
        if (containsAny(normalized, "详情", "明细")) {
            putAction(actions, "getActivityDetail", RequirementLevel.MUST, "用户表达了查看活动详情意图");
        }
        if (containsAny(normalized, "修改", "更新", "调整", "改为")) {
            if (hasActivityId(userQuery)) {
                putAction(actions, "getActivityDetail", RequirementLevel.SHOULD, "修改已有活动前建议先查询活动详情");
            }
            putAction(actions, "updateActivity", RequirementLevel.MUST, "用户表达了修改或更新活动意图");
        }

        if (actions.containsKey("configureActivityRules")
                && !hasActivityId(userQuery)
                && !containsAny(normalized, "修改", "更新", "调整", "改为")) {
            putAction(actions, "createActivity", RequirementLevel.MUST, "用户未提供 activityId，配置规则前需要先创建活动");
        }

        if (actions.containsKey("createCoupon") && !hasActivityId(userQuery)
                && !containsAny(normalized, "修改", "更新", "调整", "改为")) {
            putAction(actions, "createActivity", RequirementLevel.MUST, "用户未提供 activityId，创建优惠券前需要先创建活动");
        }

        return new LinkedHashSet<>(actions.values());
    }

    private boolean needsRuleConfiguration(String original, String normalized) {
        if (containsAny(normalized, "满减", "折扣", "打折", "规则", "门槛", "优惠力度")) {
            return true;
        }
        if (FULL_REDUCTION_PATTERN.matcher(original).find() || DISCOUNT_RATE_PATTERN.matcher(original).find()) {
            return true;
        }
        return containsAny(normalized, "优惠") && !containsAny(normalized, "优惠券");
    }

    private void putAction(Map<String, RequiredAction> actions,
                           String action,
                           RequirementLevel level,
                           String reason) {
        actions.putIfAbsent(action, new RequiredAction(action, level, reason));
    }

    private void addKeywordIfPresent(String text, Set<String> keywords, String word, String normalized) {
        if (containsAnyIgnoreCase(text, word)) {
            keywords.add(normalized);
        }
    }

    private boolean containsAny(String text, String... keywords) {
        if (text == null) {
            return false;
        }
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsAnyIgnoreCase(String text, String... keywords) {
        if (text == null) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String keyword : keywords) {
            if (lower.contains(keyword.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }
}
