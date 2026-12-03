package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Variable;
import java.util.List;

public interface SettingsDraft {

    AuthConfig getAuth();

    void setAuth(AuthConfig auth);

    List<KeyValue> getHeaders();

    void setHeaders(List<KeyValue> headers);

    List<Variable> getVariables();

    void setVariables(List<Variable> variables);
}
