package my.help.finance.sandbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "asset_sandbox_plan_workspace")
public class AssetSandboxPlanWorkspace {
    @Id
    @Column(name = "workspace_id")
    private Integer id;

    @Column(nullable = false)
    private long revision;

    @Column(name = "state_json", columnDefinition = "text", nullable = false)
    private String stateJson;
}
