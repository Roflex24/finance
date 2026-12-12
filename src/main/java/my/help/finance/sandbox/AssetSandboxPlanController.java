package my.help.finance.sandbox;

import lombok.RequiredArgsConstructor;
import my.help.finance.common.exception.BusinessValidationException;
import my.help.finance.common.exception.ConflictException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/asset-sandbox/plans")
@RequiredArgsConstructor
class AssetSandboxPlanController {
    private final AssetSandboxPlanRepository repository;
    private final JsonMapper jsonMapper;

    @GetMapping
    ResponseEntity<Workspace> workspace() {
        var stored = repository.find();
        var workspace = stored == null ? new Workspace(0, null, List.of())
                : jsonMapper.readValue(stored.stateJson(), PlanState.class).atRevision(stored.revision());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(workspace);
    }

    @PutMapping
    Workspace save(@RequestBody WorkspaceRequest request) {
        long revision = request.expectedRevision();
        var state = new PlanState(request.activePlanId(), request.plans());
        state.validate();
        if (!repository.save(revision, jsonMapper.writeValueAsString(state))) {
            throw new ConflictException("Планы изменились. Обновите список планов и попробуйте снова");
        }
        return state.atRevision(revision + 1);
    }

    record WorkspaceRequest(JsonNode revision, String activePlanId, List<Plan> plans) {
        long expectedRevision() {
            if (revision == null || !revision.isIntegralNumber() || !revision.canConvertToLong()
                    || revision.longValue() < 0 || revision.longValue() == Long.MAX_VALUE) {
                throw new BusinessValidationException("Укажите версию планов");
            }
            return revision.longValue();
        }
    }

    record Workspace(long revision, String activePlanId, List<Plan> plans) {}

    record Plan(String id, String name, List<JsonNode> assets) {}

    private record PlanState(String activePlanId, List<Plan> plans) {
        Workspace atRevision(long revision) {
            return new Workspace(revision, activePlanId, plans);
        }

        void validate() {
            if (plans == null) {
                throw new BusinessValidationException("Укажите список планов");
            }
            Set<String> ids = new HashSet<>();
            for (Plan plan : plans) {
                if (plan == null || plan.id() == null || plan.id().isBlank() || !ids.add(plan.id())) {
                    throw new BusinessValidationException("Укажите уникальные идентификаторы планов");
                }
                if (plan.name() == null || plan.name().isBlank()) {
                    throw new BusinessValidationException("Укажите названия планов");
                }
                if (plan.assets() == null || plan.assets().stream().anyMatch(asset -> asset == null || !asset.isObject())) {
                    throw new BusinessValidationException("Проверьте список активов плана");
                }
            }
            if (plans.isEmpty() ? activePlanId != null : !ids.contains(activePlanId)) {
                throw new BusinessValidationException("Выберите активный план из списка");
            }
        }
    }
}
