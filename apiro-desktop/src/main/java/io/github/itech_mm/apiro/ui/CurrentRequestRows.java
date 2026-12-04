package io.github.itech_mm.apiro.ui;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.service.project.Inheritance.InheritedRow;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

@Service
public class CurrentRequestRows {

    public record Target(Object key, String requestName, List<ComputedVariable> rows,
                         Consumer<List<ComputedVariable>> onChange, Supplier<Map<String, String>> preview,
                         Function<List<ComputedVariable>, List<InheritedRow>> inherited) {
    }

    private final ReadOnlyObjectWrapper<Target> target = new ReadOnlyObjectWrapper<>();

    private Runnable opener = () -> {
    };

    public ReadOnlyObjectProperty<Target> targetProperty() {
        return target.getReadOnlyProperty();
    }

    public void show(Target next) {
        target.set(next);
    }

    public void clear() {
        target.set(null);
    }

    public void setOpener(Runnable handler) {
        opener = handler == null ? () -> {
        } : handler;
    }

    public void open() {
        opener.run();
    }
}
