package io.quassar.legio.model;

public enum PomFile {
    POM_XML("pom.xml"), POM_LEGIO("pom.legio");

    private final String filename;

    PomFile(String filename) { this.filename = filename; }

    public String fileName() { return filename; }
    public PomFile other() { return this == POM_XML ? POM_LEGIO : POM_XML; }
}
