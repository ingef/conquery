// This file specifies
// - response type provided by the backend API
// - partial types that the reponses are built from
import type { ReactNode } from "react";

import type { Forms } from "../external-forms/config-types";
import type { FormConfigT } from "../previous-queries/list/reducer";

export interface DatasetT {
  id: string;
  label: string;
}

export interface SelectOptionT {
  label: string;
  value: number | string;
  disabled?: boolean;
  selectedLabel?: string;
  alwaysShown?: boolean;
  displayLabel?: ReactNode;
}

// Example: { min: "2019-01-01", max: "2019-12-31" }
export interface DateRangeT {
  min?: string;
  max?: string;
}

interface FilterBaseT {
  id: string;
  label: string;
  description?: string;
  tooltip?: string;
}

export interface DateRangeFilterT extends FilterBaseT {
  type: "DATE_RANGE";
  value: DateRangeT | null;
  defaultValue?: DateRangeT;
}

export interface RangeFilterValueT {
  min?: number;
  max?: number;
}
export interface RangeFilterT extends FilterBaseT {
  type: "INTEGER_RANGE" | "REAL_RANGE" | "MONEY_RANGE";
  value: RangeFilterValueT | null;
  defaultValue?: RangeFilterValueT;
  unit?: string;
  precision?: number;
  // null when unset, the backend serializes every field
  min?: number | null;
  max?: number | null;
}

export type MultiSelectFilterValueT = SelectOptionT[];
interface MultiSelectFilterBaseT extends FilterBaseT {
  unit?: string;
  options: SelectOptionT[];
  total?: number; // Not coming via the API yet, but may come soon, will be set when loading more options via autocomplete
  defaultValue?: string[];
  allowDropFile: boolean;
  creatable?: boolean;
}

export interface MultiSelectFilterT extends MultiSelectFilterBaseT {
  type: "MULTI_SELECT";
}

// Big = so many options that they need to be fetched async
// using autocomplete, pagination, etc
export interface BigMultiSelectFilterT extends MultiSelectFilterBaseT {
  type: "BIG_MULTI_SELECT";
  // Not needed in this format:
  // template: {
  //   filePath: string; // "/.../import/stable/Referenzen/example.csv",
  //   columns: string[];
  //   columnValue: string; // Unclear, what that's even needed for
  //   value: string;
  //   optionValue: string;
  // };
}

export type SelectFilterValueT = string | number;
export interface SelectFilterT extends FilterBaseT {
  type: "SELECT";
  unit?: string;
  options: SelectOptionT[];
  defaultValue: SelectFilterValueT | null;
}

export interface DateColumnT {
  options: SelectOptionT[];
  defaultValue: string | null;
  value?: string;
  tooltip: string | null; // TODO: Would be better to use undefined instead of null
}

export type FilterT =
  | DateRangeFilterT
  | SelectFilterT
  | MultiSelectFilterT
  | RangeFilterT
  | BigMultiSelectFilterT;

export interface TableT {
  id: string;
  dateColumn: DateColumnT | null;
  connectorId: string; // TODO: Get rid of two ids here (unclear when which one should be used)
  label: string;
  exclude?: boolean;
  default?: boolean; // not excluded by default
  filters: FilterT[]; // Empty array: key not defined
  selects: SelectorT[]; // Empty array: key not defined
  supportedSecondaryIds?: string[];
}

type SelectorResultDataType =
  | "NUMERIC"
  | "INTEGER"
  | "MONEY"
  | "BOOLEAN"
  | "STRING"
  | "LIST"
  | "CATEGORICAL"
  | "DATE"
  | "DATE_RANGE";

export interface SelectorResultType {
  type: SelectorResultDataType;
  elementType?: {
    type: Omit<SelectorResultDataType, "LIST">;
  };
}
type SelectorIdT = string;
export interface SelectorT {
  id: SelectorIdT;
  label: string;
  description: string;
  default?: boolean;
  resultType: SelectorResultType;
}

export interface InfoT {
  key: string;
  value: string;
}

export type ConceptIdT = string;

export interface ConceptBaseT {
  label: string;
  active?: boolean;
  detailsAvailable?: boolean;
  codeListResolvable?: boolean;
  matchingEntries: number | null; // TODO: Don't send with struct nodes (even sent with 0)
  matchingEntities: number | null; // TODO: Don't send with struct nodes (even sent with 0)
  children?: ConceptIdT[]; // Might be an empty struct or a "virtual node"
  description?: string; // Empty array: key not defined
  additionalInfos?: InfoT[]; // Empty array: key not defined
  dateRange?: DateRangeT;
  excludeFromTimeAggregation?: boolean; // To default-exclude some concepts from time aggregation
}

type ConceptStructT = ConceptBaseT;

export interface ConceptElementT extends ConceptBaseT {
  parent?: ConceptIdT; // If not set, it's nested under a struct node
  tables?: TableT[]; // Empty array: key not defined
  selects?: SelectorT[]; // Empty array: key not defined
}

export type ConceptT = ConceptElementT | ConceptStructT;

export interface FilterConfigT {
  filter: FilterT["id"]; // TODO: Rename this: "id"
  type:
    | "DATE_RANGE"
    | "INTEGER_RANGE"
    | "REAL_RANGE"
    | "MONEY_RANGE"
    | "STRING"
    | "SELECT"
    | "MULTI_SELECT"
    | "BIG_MULTI_SELECT";
  value:
    | DateRangeT
    | RangeFilterValueT
    | SelectFilterValueT
    | string
    | SelectOptionT["value"][];
}

interface DateColumnConfigT {
  value: string;
}

export interface TableConfigT {
  id: TableT["id"];
  filters?: FilterConfigT[];
  dateColumn?: DateColumnConfigT;
  selects: SelectorIdT[];
}

export interface QueryConceptNodeT {
  type: "CONCEPT";
  ids: ConceptIdT[];
  label?: string; // Used to expand
  excludeFromTimeAggregation: boolean; // TODO: Not used
  excludeFromSecondaryId: boolean;
  tables: TableConfigT[];
  selects?: SelectorIdT[];
}

export type QueryIdT = string;
export interface SavedQueryNodeT {
  type: "SAVED_QUERY";
  excludeFromSecondaryId: boolean;
  query: QueryIdT; // TODO: rename this "id"
}

export interface OrNodeT {
  type: "OR";
  children: (QueryConceptNodeT | SavedQueryNodeT)[];
}

export interface DateRestrictionNodeT {
  type: "DATE_RESTRICTION";
  dateRange: DateRangeT;
  child: OrNodeT;
}

export interface NegationNodeT {
  type: "NEGATION";
  child: DateRestrictionNodeT | OrNodeT;
}

export interface AndNodeT {
  type: "AND";
  children: (DateRestrictionNodeT | NegationNodeT | OrNodeT)[];
}
interface BaseQueryT {
  type: "CONCEPT_QUERY";
}

interface ExternalResolvedQueryT extends BaseQueryT {
  // TODO: Add whatever other fields are here
  root: {
    type: "EXTERNAL_RESOLVED";
  };
}

export interface AndQueryT extends BaseQueryT {
  secondaryId?: string;
  root: AndNodeT;
}
interface NegationQueryT extends BaseQueryT {
  root: NegationNodeT;
}
interface DateRestrictionQueryT extends BaseQueryT {
  root: DateRestrictionNodeT;
}
export type QueryT =
  | AndQueryT
  | NegationQueryT
  | DateRestrictionQueryT
  | ExternalResolvedQueryT;
export type QueryNodeT =
  | AndNodeT
  | NegationNodeT
  | DateRestrictionNodeT
  | OrNodeT
  | QueryConceptNodeT
  | SavedQueryNodeT;

// ---------------------------------------
// ---------------------------------------
// API RESPONSES
// ---------------------------------------
// ---------------------------------------
export type GetDatasetsResponseT = DatasetT[];

interface TranslatableString {
  de: string;
  en?: string;
}

export interface QueryUploadConfigT {
  ids: {
    name: string;
    label: TranslatableString;
    description: TranslatableString;
  }[];
}

export interface GetFrontendConfigResponseT {
  versions: {
    name: string;
    version: string | null; // probably shouldn't be nullable at all
    buildTime: string | null; // should be optional, not null
  }[];
  /** ISO 4217 code of the currency that money columns hold */
  currency: string;
  queryUpload: QueryUploadConfigT;
  manualUrl?: string;
  contactEmail?: string;
  observationPeriodStart?: string; // yyyy-mm-dd format, start of the data
}

export type GetConceptResponseT = Record<ConceptIdT, ConceptElementT>;

export interface SecondaryId {
  id: string;
  label: string;
  description?: string;
}

export interface GetConceptsResponseT {
  secondaryIds: SecondaryId[];
  concepts: {
    [conceptId: ConceptIdT]: ConceptStructT | ConceptElementT;
  };
}

// TODO: This actually returns GETQueryResponseT => a lot of unused fields
export interface PostQueriesResponseT {
  id: QueryIdT;
}

type ColumnDescriptionKind =
  | "INTEGER"
  | "NUMERIC"
  | "BOOLEAN"
  | "STRING"
  | "MONEY"
  | "DATE"
  | "DATE_RANGE"
  | "LIST[DATE_RANGE]"
  | "LIST[STRING]";

interface ColumnDescriptionSemanticColumn {
  type: "COLUMN";
  column: string;
}
export interface ColumnDescriptionSemanticConceptColumn {
  type: "CONCEPT_COLUMN";
  concept: string;
}
interface ColumnDescriptionSemanticSelect {
  type: "SELECT";
  select: string;
}
interface ColumnDescriptionSemanticSecondaryId {
  type: "SECONDARY_ID";
  secondaryId: string;
}
export interface ColumnDescriptionSemanticId {
  type: "ID";
  kind: string;
}
interface ColumnDescriptionSemanticEventDate {
  type: "EVENT_DATE";
}
interface ColumnDescriptionSemanticSources {
  type: "SOURCES";
}
interface ColumnDescriptionSemanticCategorical {
  type: "CATEGORICAL";
}
interface ColumnDescriptionSemanticResolution {
  type: "RESOLUTION";
}
interface ColumnDescriptionSemanticGroup {
  type: "GROUP";
}
interface ColumnDescriptionSemanticHidden {
  type: "HIDDEN";
}

type ColumnDescriptionSemantic =
  | ColumnDescriptionSemanticId
  | ColumnDescriptionSemanticSecondaryId
  | ColumnDescriptionSemanticSelect
  | ColumnDescriptionSemanticConceptColumn
  | ColumnDescriptionSemanticColumn // Probably won't be used by us
  | ColumnDescriptionSemanticEventDate
  | ColumnDescriptionSemanticSources
  | ColumnDescriptionSemanticCategorical // Probably won't be used by us
  | ColumnDescriptionSemanticResolution // Probably won't be used by us
  | ColumnDescriptionSemanticGroup
  | ColumnDescriptionSemanticHidden;

export interface ColumnDescription {
  // `label` matches column name in CSV
  // So it's more of an id, TODO: rename this to 'id',
  label: string;
  description: string | null;

  type: ColumnDescriptionKind;
  semantics: ColumnDescriptionSemantic[];

  // More of a "real" label, TODO: rename this to "label"
  defaultLabel: string;

  // NOT USED BY US:
  selectId: string | null;
  userConceptLabel: string | null;
}

export interface ResultUrlWithLabel {
  label: string;
  url: string;
}

// TODO: This actually returns GETQueryResponseT => a lot of unused fields
export interface GetQueryResponseDoneT {
  status: "DONE" | "NEW"; // NEW might mean canceled (query not (yet) executed)
  label: string;
  numberOfResults: number | null;
  resultUrls: ResultUrlWithLabel[];
  columnDescriptions: ColumnDescription[] | null;
  queryType: "CONCEPT_QUERY" | "SECONDARY_ID_QUERY";
  requiredTime: number; // In ms, unused at the moment
  containsDates: boolean;
  previewAvailable: boolean; // Whether /queries/{id}/statistics can be requested (not the case for most forms)
}

interface GetQueryRunningResponseT {
  status: "RUNNING";
  progress: number | null;
}

// TODO: This actually returns GETQueryResponseT => a lot of unused fields
export interface GetQueryErrorResponseT {
  status: "FAILED" | "CANCELED";
  error: ErrorResponseT | null;
}

export interface ErrorResponseT {
  message?: string; // Localized error message (based on Accept-Language header) to show to users
  code: string; // Previously used to translate to localized messages, now unused
}

type GetQueryResponseStatusT =
  | GetQueryRunningResponseT
  | GetQueryResponseDoneT
  | GetQueryErrorResponseT;

interface GetQueryResponseCommon {
  id: QueryIdT;
  label: string;
  createdAt: string; // ISO timestamp: 2019-06-18T11:11:50.528626+02:00
  own: boolean;
  shared: boolean;
  system: boolean;
  tags: string[];
  query: QueryT;
  secondaryId: string | null;
  owner: string; // TODO: Remove. Not used. And it's actually an ID
  ownerName: string;
  groups?: UserGroupIdT[];
  canExpand?: boolean;
  availableSecondaryIds?: string[];
}

export type GetQueryResponseT = GetQueryResponseCommon &
  GetQueryResponseStatusT;

// TODO: This actually returns a lot of unused fields, see above
// TODO: But actually, it's not correct, because some fields are not
//       returned on the LIST response, which ARE returned in the
//       single result response
export type GetQueriesResponseT = (GetQueryResponseCommon &
  GetQueryResponseDoneT)[];

export interface PostConceptResolveResponseT {
  resolvedConcepts?: ConceptIdT[];
  unknownCodes?: ConceptIdT[]; // TODO: Use "unknownConcepts"
}

interface FilterSuggestion {
  label: string;
  value: string;
  optionValue?: string;
  disabled?: boolean;
}

export interface PostFilterResolveResponseT {
  unknownCodes: string[];
  resolvedFilter?: {
    filterId: FilterT["id"];
    tableId: TableT["id"];
    value: FilterSuggestion[];
  };
}

export type PostFilterSuggestionsResponseT = {
  total: number;
  values: FilterSuggestion[];
};

export type GetFormQueriesResponseT = Forms;

export interface PermissionsT {
  [permission: string]: boolean;
}

export type UserGroupIdT = string;
export interface UserGroupT {
  id: UserGroupIdT;
  label: string;
}

export interface NewsItemT {
  id: string;
  title: string;
  description: string;
  link: string | null;
  date: string; // ISO date
}

export type GetNewsResponseT = NewsItemT[];

export interface GetMeResponseT {
  userName: string;
  datasetAbilities: Record<DatasetT["id"], PermissionsT>;
  groups: UserGroupT[];
  hideLogoutButton?: boolean;
}

export interface PostLoginResponseT {
  access_token: string;
}

export type GetFormConfigsResponseT = FormConfigT[];

export type GetDefaultFoldersResponseT = string[];

export type GetFormConfigResponseT = FormConfigT;

export type UploadQueryResponseT = {
  resolved: number;
  unresolvedId: string[][];
  unreadableDate: string[][];
};

export interface HistorySources {
  all: { label: string; name: TableT["id"] }[];
  default: { label: string; name: TableT["id"] }[];
}

export type GetEntityHistoryDefaultParamsResponse = HistorySources & {
  searchConcept: string | null; // concept id
  searchConnector: string | null; // connector id within the searchConcept, the table that holds the searchFilters
  searchFilters?: string[]; // allowlisted filter ids within the searchConnector
  prioritizedIdColumns: string[]; // id kinds, most recognizable first
};

export interface EntityInfo {
  label: string;
  value: string;
  type: ColumnDescriptionKind;
  semantics: ColumnDescriptionSemantic[];
}

type TimeStratifiedValue = number | string | string[];

interface TimeStratifiedInfoQuarter {
  quarter: number;
  values: {
    [label: string]: TimeStratifiedValue;
  };
}

interface TimeStratifiedInfoYear {
  year: number;
  values: {
    [label: string]: TimeStratifiedValue;
  };
  quarters: TimeStratifiedInfoQuarter[];
}

export interface TimeStratifiedInfo {
  label: string;
  description: string | null;
  totals: {
    [label: string]: TimeStratifiedValue;
  };
  // `columns[].label` matches with
  // `year.values` and `year.quarters[].values`
  columns: ColumnDescription[];
  years: TimeStratifiedInfoYear[];
}

export type GetEntityHistoryResponse = {
  resultUrls: ResultUrlWithLabel[];
  columnDescriptions: ColumnDescription[];
  infos: EntityInfo[];
  timeStratifiedInfos: TimeStratifiedInfo[];
};

export type PostResolveEntitiesResponse = {
  [idKind: string]: string; // idKind is the key, the value is the resolved ID
}[];

type BaseStatistics = {
  label: string;
  description?: string;
  count: number;
  nullValues: number;
};

export type BarStatistics = BaseStatistics & {
  chart: "HISTO";
  type: "INTEGER" | "DECIMAL" | "MONEY" | "STRING" | "REAL";
  entries: { label: string; value: number }[];
  extras: { [key: string]: string };
};

export type DateStatistics = BaseStatistics & {
  chart: "DATES";
  type: "DATE_RANGE" | "DATE";
  monthCounts: Record<string, number>;
  span: {
    min: string; // format "yyyy-MM-dd"
    max: string;
  };
};

export type PreviewStatistics = BarStatistics | DateStatistics;

export type PreviewStatisticsResponse = {
  entities: number;
  total: number; // Number of rows
  statistics: PreviewStatistics[];
  dateRange: DateRangeT;
};
