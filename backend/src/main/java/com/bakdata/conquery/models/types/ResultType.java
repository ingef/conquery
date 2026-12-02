package com.bakdata.conquery.models.types;

import com.bakdata.conquery.models.events.MajorTypeId;
import com.fasterxml.jackson.annotation.JsonCreator;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NonNull;

public sealed interface ResultType permits ResultType.Primitive, ResultType.ListT {

	public static ResultType resolveResultType(MajorTypeId majorTypeId) {
		return switch (majorTypeId) {
			case STRING -> Primitive.STRING;
			case BOOLEAN -> Primitive.BOOLEAN;
			case DATE -> Primitive.DATE;
			case DATE_RANGE -> Primitive.DATE_RANGE;
			case INTEGER -> Primitive.INTEGER;
			case MONEY -> Primitive.MONEY;
			case DECIMAL, REAL -> Primitive.NUMERIC;
		};
	}

	String typeInfo();

	enum Primitive implements ResultType {
		BOOLEAN {
		}, INTEGER {
		}, NUMERIC {
		}, DATE {
		}, DATE_RANGE {
		}, STRING {
		}, MONEY {
		};

		@Override
		public String toString() {
			return typeInfo();
		}

		@Override
		public String typeInfo() {
			return name();
		}


	}

	@Data
	@EqualsAndHashCode(callSuper = false)
	final class ListT<T> implements ResultType {

		@NonNull
		private final ResultType elementType;

		@JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
		public ListT(@NonNull ResultType elementType) {
			this.elementType = elementType;
		}

		@Override
		public String toString() {
			return typeInfo();
		}

		@Override
		public String typeInfo() {
			return "LIST[" + elementType.typeInfo() + "]";
		}
	}
}
