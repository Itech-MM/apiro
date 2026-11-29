package io.github.itech_mm.apiro.ui;

import java.util.ArrayList;
import java.util.List;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.ObservableSet;
import javafx.collections.SetChangeListener;

public final class Subscriptions {

    private final List<Runnable> undo = new ArrayList<>();

    public <T> void on(ObservableValue<T> property, ChangeListener<? super T> listener) {
        property.addListener(listener);
        undo.add(() -> property.removeListener(listener));
    }

    public <E> void on(ObservableList<E> list, ListChangeListener<? super E> listener) {
        list.addListener(listener);
        undo.add(() -> list.removeListener(listener));
    }

    public <E> void on(ObservableSet<E> set, SetChangeListener<? super E> listener) {
        set.addListener(listener);
        undo.add(() -> set.removeListener(listener));
    }

    public void close() {
        for (int i = undo.size() - 1; i >= 0; i--) {
            undo.get(i).run();
        }
        undo.clear();
    }
}
