package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Variable;
import java.util.List;

public final class FolderDraft implements SettingsDraft {

    private AuthConfig auth;

    private List<KeyValue> headers;

    private List<Variable> variables;

    private List<ComputedVariable> computed;

    public FolderDraft(Folder source) {
        auth = source.auth();
        headers = source.headers();
        variables = source.variables();
        computed = source.computed();
    }

    @Override
    public AuthConfig getAuth() {
        return auth;
    }

    @Override
    public void setAuth(AuthConfig auth) {
        this.auth = auth;
    }

    @Override
    public List<KeyValue> getHeaders() {
        return headers;
    }

    @Override
    public void setHeaders(List<KeyValue> headers) {
        this.headers = headers;
    }

    @Override
    public List<Variable> getVariables() {
        return variables;
    }

    @Override
    public void setVariables(List<Variable> variables) {
        this.variables = variables;
    }

    public List<ComputedVariable> getComputed() {
        return computed;
    }

    public void setComputed(List<ComputedVariable> computed) {
        this.computed = computed;
    }

    public Folder applyTo(Folder current) {
        AuthConfig chosen = auth == null || auth.isInherit() ? null : auth;
        return new Folder(current.id(), current.name(), chosen, headers, variables, current.settings(),
                current.items(), computed);
    }
}
