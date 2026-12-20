package com.repopulse.understanding.graph;

public enum Layer {
    CONTROLLER("Controllers"),
    SERVICE("Services"),
    COMPONENT("Components"),
    REPOSITORY("Repositories"),
    ENTITY("Entities"),
    CONFIG("Config"),
    DTO("DTOs"),
    UTIL("Utils"),
    OTHER("Other");

    private final String pluralTitle;

    Layer(String pluralTitle) {
        this.pluralTitle = pluralTitle;
    }

    public String getPluralTitle() {
        return pluralTitle;
    }

    public boolean isAlwaysVisible() {
        return this == CONTROLLER || this == SERVICE || this == REPOSITORY || this == COMPONENT;
    }
}
