import { BanIcon } from "lucide-react";
import { Fragment } from "react";
import { useTranslation } from "react-i18next";
import { tv } from "tailwind-variants";

import type {
  ColumnDescriptionSemanticConceptColumn,
  TimeStratifiedInfo,
} from "../api/types";
import { exists } from "../common/helpers/exists";
import { getConceptById } from "../concept-trees/globalTreeStoreHelper";
import {
  Tooltip,
  TooltipTarget,
  TooltipTrigger,
} from "../ui-components/Tooltip";
import { C2 } from "../ui-components/Typography";

import { ConceptBubble } from "./ConceptBubble";

const container = tv({
  base: [
    "grid place-items-center",
    "gap-x-[3px] gap-y-0",
    "max-w-full",
    "overflow-x-auto",
    "p-[10px]",
  ],
});

const emptyMsg = tv({
  base: ["flex items-center", "gap-[10px]", "my-10", "text-gray-600"],
});

const cell = tv({
  base: ["h-[14px] w-[14px]"],
  variants: {
    filled: {
      true: "bg-primary-200",
      false: "bg-gray-100",
    },
  },
});

interface CategoricalValue {
  key: string;
  label: string;
  tooltip?: string;
}

type ResolveCategoricalValue = (value: string) => CategoricalValue | undefined;

const compareLabels = (a: string, b: string) => {
  const numericA = Number(a);
  const numericB = Number(b);

  if (!Number.isNaN(numericA) && !Number.isNaN(numericB)) {
    return numericA - numericB;
  }

  return a.localeCompare(b);
};

const resolveTextValue: ResolveCategoricalValue = (value) => ({
  key: value,
  label: value,
  tooltip: value,
});

const createTimeStratifiedCategoricalMatrix = (
  years: TimeStratifiedInfo["years"],
  columnLabel: string,
  resolveValue: ResolveCategoricalValue,
) => {
  const sortedYears = [...years].sort((a, b) => b.year - a.year);
  const values = new Map<string, CategoricalValue>();
  const valuesPerYear = sortedYears.map((year) => {
    const value = year.values[columnLabel];
    const rawValues =
      typeof value === "string" ? [value] : Array.isArray(value) ? value : [];
    const resolvedValues = rawValues.map(resolveValue).filter(exists);

    for (const resolvedValue of resolvedValues) {
      values.set(resolvedValue.key, resolvedValue);
    }

    return [
      ...new Set(resolvedValues.map((resolvedValue) => resolvedValue.key)),
    ];
  });

  return {
    years: sortedYears.map((year) => year.year),
    values: [...values.values()].sort(
      (a, b) => compareLabels(a.label, b.label) || a.key.localeCompare(b.key),
    ),
    valuesPerYear,
  };
};

export const TimeStratifiedCategoricalChart = ({
  timeStratifiedInfo,
}: {
  timeStratifiedInfo: TimeStratifiedInfo;
}) => {
  const { t } = useTranslation();
  const conceptColumn = timeStratifiedInfo.columns.find((column) =>
    column.semantics.some((semantic) => semantic.type === "CONCEPT_COLUMN"),
  );
  const categoricalColumn =
    conceptColumn ??
    timeStratifiedInfo.columns.find(
      (column) => column.type === "STRING" || column.type === "LIST[STRING]",
    );

  if (!categoricalColumn) return null;

  const conceptSemantic = categoricalColumn.semantics.find(
    (semantic): semantic is ColumnDescriptionSemanticConceptColumn =>
      semantic.type === "CONCEPT_COLUMN",
  );
  const resolveValue: ResolveCategoricalValue = conceptSemantic
    ? (value) => {
        const concept = getConceptById(value, conceptSemantic.concept);
        if (!concept) return undefined;

        return {
          key: value,
          label: concept.label,
          tooltip: concept.description,
        };
      }
    : resolveTextValue;

  const { years, values, valuesPerYear } =
    createTimeStratifiedCategoricalMatrix(
      timeStratifiedInfo.years,
      categoricalColumn.label,
      resolveValue,
    );

  if (values.length === 0) {
    return (
      <div className={container()}>
        <div className={emptyMsg()}>
          <BanIcon />
          <C2 as="span">{t("history.noData")}</C2>
        </div>
      </div>
    );
  }

  return (
    <div
      className={container()}
      style={{
        gridTemplateColumns: `repeat(${values.length + 1}, 1fr)`,
      }}
    >
      <div />
      {values.map((value) => (
        <TooltipTrigger key={value.key}>
          <TooltipTarget
            as={ConceptBubble}
            className="max-w-[25vh] text-center wrap-anywhere"
            excludeFromTabOrder
          >
            {value.label}
          </TooltipTarget>
          <Tooltip>{value.tooltip}</Tooltip>
        </TooltipTrigger>
      ))}
      {years.map((year, yearIndex) => (
        <Fragment key={year}>
          <C2>{year}</C2>
          {values.map((value) => (
            <div
              key={value.key}
              className={cell({
                filled: valuesPerYear[yearIndex].includes(value.key),
              })}
            />
          ))}
        </Fragment>
      ))}
    </div>
  );
};
