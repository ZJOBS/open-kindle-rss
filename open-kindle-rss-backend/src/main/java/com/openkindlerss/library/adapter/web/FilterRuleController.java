package com.openkindlerss.library.adapter.web;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.library.application.FilterPreviewView;
import com.openkindlerss.library.application.FilterRuleService;
import com.openkindlerss.library.application.FilterRuleUpdate;
import com.openkindlerss.library.application.FilterRuleView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前用户过滤规则 CRUD 与预览 API。
 *
 * <p>所有端点由全局认证拦截器保护；写端点受 CSRF 校验。规则归属由会话用户 ID 约束，
 * 不存在或不属于当前用户时统一返回 404；预览只读不写入任何规则或条目状态。
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1/filter-rules")
@Tag(name = "过滤规则", description = "当前用户过滤规则 CRUD 与只读预览")
public class FilterRuleController {

    private final FilterRuleService filterRuleService;

    public FilterRuleController(FilterRuleService filterRuleService) {
        this.filterRuleService = filterRuleService;
    }

    @GetMapping
    @Operation(
        operationId = "listFilterRules",
        summary = "列出当前用户过滤规则",
        description = "按应用顺序返回当前用户的全部过滤规则。")
    FilterRuleListResponse list(AuthenticatedSession session) {
        return new FilterRuleListResponse(filterRuleService.list(session.userId()));
    }

    @PostMapping
    @Operation(
        operationId = "createFilterRule",
        summary = "创建过滤规则",
        description = "校验字段、操作符、长度与作用域后创建规则；当前仅支持 CONTAINS、NOT_CONTAINS 与 EQUALS。")
    ResponseEntity<FilterRuleResponse> create(
        AuthenticatedSession session, @RequestBody CreateRequest request) {
        FilterRuleView rule = filterRuleService.create(
            session.userId(),
            request.subscriptionId(),
            request.name(),
            request.field(),
            request.operator(),
            request.value(),
            request.enabled());
        return ResponseEntity.status(HttpStatus.CREATED).body(new FilterRuleResponse(rule));
    }

    @PatchMapping("/{id}")
    @Operation(
        operationId = "updateFilterRule",
        summary = "更新过滤规则",
        description = "仅更新请求中提交的字段；显式提交 subscriptionId: null 可清除订阅作用域。")
    FilterRuleResponse update(
        AuthenticatedSession session,
        @Parameter(description = "过滤规则主键") @PathVariable UUID id,
        @RequestBody UpdateRequest request) {
        FilterRuleUpdate update = new FilterRuleUpdate(
            request.isSubscriptionIdPresent(),
            request.getSubscriptionId(),
            request.getName(),
            request.getField(),
            request.getOperator(),
            request.getValue(),
            request.getEnabled(),
            request.getPosition());
        return new FilterRuleResponse(filterRuleService.update(session.userId(), id, update));
    }

    @DeleteMapping("/{id}")
    @Operation(
        operationId = "deleteFilterRule",
        summary = "删除过滤规则",
        description = "删除当前用户的过滤规则；不存在或不属于当前用户时返回 404。")
    ResponseEntity<Void> delete(
        AuthenticatedSession session,
        @Parameter(description = "过滤规则主键") @PathVariable UUID id) {
        filterRuleService.delete(session.userId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/preview")
    @Operation(
        operationId = "previewFilterRules",
        summary = "只读预览过滤规则效果",
        description = "对近期条目应用当前用户已启用规则，返回逐条命中结果与统计；不写入规则或条目状态。")
    FilterPreviewView preview(
        AuthenticatedSession session,
        @RequestBody(required = false) PreviewRequest request) {
        Integer limit = request == null ? null : request.limit();
        return filterRuleService.preview(session.userId(), limit);
    }

    @Schema(name = "FilterRuleCreateRequest", description = "创建过滤规则请求")
    public record CreateRequest(
        @Schema(description = "可选作用域订阅 ID；省略或 null 表示用户级规则", format = "uuid")
        UUID subscriptionId,
        @Schema(description = "规则名称，按服务端校验规则必填并限制长度")
        String name,
        @Schema(description = "匹配字段：TITLE、AUTHOR、SUMMARY 或 BODY", example = "TITLE")
        String field,
        @Schema(description = "匹配操作符：CONTAINS、NOT_CONTAINS 或 EQUALS（REGEX 当前未启用）", example = "CONTAINS")
        String operator,
        @Schema(description = "匹配值，按服务端校验规则必填并限制长度")
        String value,
        @Schema(description = "是否启用；缺省按服务端默认值处理")
        Boolean enabled) {
    }

    @Schema(name = "FilterRulePreviewRequest", description = "过滤规则只读预览请求")
    public record PreviewRequest(
        @Schema(description = "评估条目数量上限；缺省使用服务端默认值")
        Integer limit) {
    }

    /**
     * PATCH 请求体；通过 setter 记录 subscriptionId 是否显式出现，以支持提交 null 清除订阅作用域。
     */
    @Schema(name = "FilterRuleUpdateRequest", description = "过滤规则 PATCH 请求；仅提交的字段会被更新")
    public static final class UpdateRequest {

        @Schema(description = "作用域订阅 ID；显式提交 null 表示清除订阅作用域并改为用户级规则", format = "uuid")
        private UUID subscriptionId;
        private boolean subscriptionIdPresent;
        @Schema(description = "新规则名称")
        private String name;
        @Schema(description = "新匹配字段：TITLE、AUTHOR、SUMMARY 或 BODY")
        private String field;
        @Schema(description = "新匹配操作符：CONTAINS、NOT_CONTAINS 或 EQUALS")
        private String operator;
        @Schema(description = "新匹配值")
        private String value;
        @Schema(description = "新启用状态")
        private Boolean enabled;
        @Schema(description = "新排序位置")
        private Integer position;

        public UUID getSubscriptionId() {
            return subscriptionId;
        }

        @JsonSetter("subscriptionId")
        public void setSubscriptionId(UUID subscriptionId) {
            this.subscriptionId = subscriptionId;
            this.subscriptionIdPresent = true;
        }

        @Schema(hidden = true)
        public boolean isSubscriptionIdPresent() {
            return subscriptionIdPresent;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getField() {
            return field;
        }

        public void setField(String field) {
            this.field = field;
        }

        public String getOperator() {
            return operator;
        }

        public void setOperator(String operator) {
            this.operator = operator;
        }

        public String getValue() {
            return value;
        }

        public void setValue(String value) {
            this.value = value;
        }

        public Boolean getEnabled() {
            return enabled;
        }

        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }

        public Integer getPosition() {
            return position;
        }

        public void setPosition(Integer position) {
            this.position = position;
        }
    }

    @Schema(description = "单条过滤规则响应")
    public record FilterRuleResponse(
        @Schema(description = "过滤规则视图") FilterRuleView rule) {
    }

    @Schema(description = "过滤规则列表响应")
    public record FilterRuleListResponse(
        @Schema(description = "按应用顺序排列的过滤规则") List<FilterRuleView> items) {
    }
}
