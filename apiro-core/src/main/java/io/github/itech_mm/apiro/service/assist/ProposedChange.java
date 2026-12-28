package io.github.itech_mm.apiro.service.assist;

import com.google.gson.JsonObject;
import java.util.Set;
import java.util.UUID;

/**
 * A single declarative, non-destructive change inside a ProposalSet.
 */
public record ProposedChange(
        String id,
        String type,
        String summary,
        String targetId,
        JsonObject payload) {

    public static final String CREATE_FOLDER = "CreateFolder";
    public static final String UPDATE_FOLDER = "UpdateFolder";
    public static final String MOVE_ITEM = "MoveItem";
    public static final String CREATE_REQUEST = "CreateRequest";
    public static final String UPDATE_REQUEST = "UpdateRequest";
    public static final String CREATE_ENVIRONMENT = "CreateEnvironment";
    public static final String SET_VARIABLE = "SetVariable";
    public static final String CREATE_SCENARIO = "CreateScenario";
    public static final String ADD_SCENARIO_STEP = "AddScenarioStep";
    public static final String UPDATE_SCENARIO_STEP = "UpdateScenarioStep";
    public static final String ADD_EDGE = "AddEdge";
    public static final String UPDATE_EDGE = "UpdateEdge";
    public static final String DELETE_SCENARIO = "DeleteScenario";
    public static final String DELETE_SCENARIO_STEP = "DeleteScenarioStep";
    public static final String DELETE_EDGE = "DeleteEdge";
    public static final String ADD_ASSERTION = "AddAssertion";
    public static final String ADD_CAPTURE = "AddCapture";
    public static final String ADD_COMPUTED_VARIABLE = "AddComputedVariable";
    public static final String SET_BODY = "SetBody";
    public static final String ADD_DATASET_ROWS = "AddDatasetRows";
    public static final String ADD_MOCK_RULE = "AddMockRule";
    public static final String IMPORT_ITEMS = "ImportItems";
    public static final String APPLY_MANIFEST_SYNC = "ApplyManifestSync";

    public static final Set<String> ALLOWED_TYPES = Set.of(
            CREATE_FOLDER,
            UPDATE_FOLDER,
            MOVE_ITEM,
            CREATE_REQUEST,
            UPDATE_REQUEST,
            CREATE_ENVIRONMENT,
            SET_VARIABLE,
            CREATE_SCENARIO,
            ADD_SCENARIO_STEP,
            UPDATE_SCENARIO_STEP,
            ADD_EDGE,
            UPDATE_EDGE,
            DELETE_SCENARIO,
            DELETE_SCENARIO_STEP,
            DELETE_EDGE,
            ADD_ASSERTION,
            ADD_CAPTURE,
            ADD_COMPUTED_VARIABLE,
            SET_BODY,
            ADD_DATASET_ROWS,
            ADD_MOCK_RULE,
            IMPORT_ITEMS,
            APPLY_MANIFEST_SYNC);

    public ProposedChange {
        id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id.trim();
        type = type == null ? "" : type.trim();
        summary = summary == null ? "" : summary.trim();
        targetId = targetId == null ? "" : targetId.trim();
        payload = payload == null ? new JsonObject() : payload.deepCopy();
    }
}
