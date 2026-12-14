package io.quassar.reader.model;

import java.util.Objects;

public record Property(String name, Value value, Origin origin, String constructorType, int position, String valueSource) {
	public enum Origin { EXPLICIT, DEFAULT }

	public Property(String name, Value value, Origin origin, String constructorType, int position) {
		this(name, value, origin, constructorType, position, "");
	}

	public Property(String name, Value value, Origin origin, String constructorType) {
		this(name, value, origin, constructorType, -1);
	}

	public Property(String name, Value value, Origin origin) {
		this(name, value, origin, "", -1);
	}

	public Property(String name, Value value) {
		this(name, value, Origin.EXPLICIT);
	}
	// Source spelling is used for parsing when the metamodel is available.
	@Override public boolean equals(Object other) {
		return other instanceof Property property
				&& Objects.equals(name, property.name) && Objects.equals(value, property.value)
				&& origin == property.origin && Objects.equals(constructorType, property.constructorType)
				&& position == property.position;
	}

	@Override public int hashCode() {
		return Objects.hash(name, value, origin, constructorType, position);
	}

}
