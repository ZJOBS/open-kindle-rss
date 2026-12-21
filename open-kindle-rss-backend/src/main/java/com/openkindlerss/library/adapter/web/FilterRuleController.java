package com.openkindlerss.library.adapter.web;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.library.application.FilterPreviewView;
import com.openkindlerss.library.application.FilterRuleService;
import com.openkindlerss.library.application.FilterRuleUpdate;
import com.openkindlerss.library.application.FilterRuleView;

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
public class FilterRuleController {

    private final FilterRuleService filterRuleService;

    public FilterRuleController(FilterRuleService filterRuleService) {
        this.filterRuleService = filterRuleService;
    }

    @GetMapping
    FilterRuleListResponse list(AuthenticatedSession session) {
        return new FilterRuleListResponse(filterRuleService.list(session.userId()));
    }

    @PostMapping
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
    FilterRuleResponse update(
        AuthenticatedSession session,
        @PathVariable UUID id,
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
    ResponseEntity<Void> delete(AuthenticatedSession session, @PathVariable UUID id) {
        filterRuleService.delete(session.userId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/preview")
    FilterPreviewView preview(
        AuthenticatedSession session,
        @RequestBody(required = false) PreviewRequest request) {
        Integer limit = request == null ? null : request.limit();
        return filterRuleService.preview(session.userId(), limit);
    }

    public record CreateRequest(
        UUID subscriptionId,
        String name,
        String field,
        String operator,
        String value,
        Boolean enabled) {
    }

    public record PreviewRequest(Integer limit) {
    }

    /**
     * PATCH 请求体；通过 setter 记录 subscriptionId 是否显式出现，以支持提交 null 清除订阅作用域。
     */
    public static final class UpdateRequest {

        private UUID subscriptionId;
        private boolean subscriptionIdPresent;
        private String name;
        private String field;
        private String operator;
        private String value;
        private Boolean enabled;
        private Integer position;

        public UUID getSubscriptionId() {
            return subscriptionId;
        }

        @JsonSetter("subscriptionId")
        public void setSubscriptionId(UUID subscriptionId) {
            this.subscriptionId = subscriptionId;
            this.subscriptionIdPresent = true;
        }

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

    public record FilterRuleResponse(FilterRuleView rule) {
    }

    public record FilterRuleListResponse(List<FilterRuleView> items) {
    }
}
