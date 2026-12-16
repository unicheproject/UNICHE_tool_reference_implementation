// The option lists of the Repository's metadata form: languages, licences, place roles.
//
// They are the `x-options` of the Repository's OpenAPI document, copied from the tracked version
// (docs/repository_integration/repository-openapi.yaml). When `make repository-api-check` reports
// a change in one of those lists, update this file with it. A value that is not in a list is still
// shown and kept; the lists only feed the dropdowns.

export interface Option {
  value: string
  label: string
}

/** LocalizedText.lang: a BCP 47 language tag; `und` when the language is unknown. */
export const LANGUAGES: Option[] = [
  { value: "en", label: "English" },
  { value: "bg", label: "Bulgarian" },
  { value: "hr", label: "Croatian" },
  { value: "cs", label: "Czech" },
  { value: "da", label: "Danish" },
  { value: "nl", label: "Dutch" },
  { value: "et", label: "Estonian" },
  { value: "fi", label: "Finnish" },
  { value: "fr", label: "French" },
  { value: "de", label: "German" },
  { value: "el", label: "Greek" },
  { value: "hu", label: "Hungarian" },
  { value: "ga", label: "Irish" },
  { value: "it", label: "Italian" },
  { value: "lv", label: "Latvian" },
  { value: "lt", label: "Lithuanian" },
  { value: "mt", label: "Maltese" },
  { value: "pl", label: "Polish" },
  { value: "pt", label: "Portuguese" },
  { value: "ro", label: "Romanian" },
  { value: "sk", label: "Slovak" },
  { value: "sl", label: "Slovenian" },
  { value: "es", label: "Spanish" },
  { value: "sv", label: "Swedish" },
  { value: "und", label: "Unknown language" },
]

/** RightsMetadata.license: a licence or rights statement, stored as a link. */
export const LICENSES: Option[] = [
  { value: "http://creativecommons.org/publicdomain/zero/1.0/", label: "CC0 1.0 - Public domain dedication" },
  { value: "http://creativecommons.org/publicdomain/mark/1.0/", label: "Public Domain Mark 1.0" },
  { value: "http://creativecommons.org/licenses/by/4.0/", label: "CC BY 4.0 - Attribution" },
  { value: "http://creativecommons.org/licenses/by-sa/4.0/", label: "CC BY-SA 4.0 - Attribution, share alike" },
  { value: "http://creativecommons.org/licenses/by-nd/4.0/", label: "CC BY-ND 4.0 - Attribution, no derivatives" },
  { value: "http://creativecommons.org/licenses/by-nc/4.0/", label: "CC BY-NC 4.0 - Attribution, non-commercial" },
  { value: "http://creativecommons.org/licenses/by-nc-sa/4.0/", label: "CC BY-NC-SA 4.0 - Attribution, non-commercial, share alike" },
  { value: "http://creativecommons.org/licenses/by-nc-nd/4.0/", label: "CC BY-NC-ND 4.0 - Attribution, non-commercial, no derivatives" },
  { value: "http://creativecommons.org/licenses/by/3.0/", label: "CC BY 3.0 - Attribution" },
  { value: "http://creativecommons.org/licenses/by-sa/3.0/", label: "CC BY-SA 3.0 - Attribution, share alike" },
  { value: "http://creativecommons.org/licenses/by-nd/3.0/", label: "CC BY-ND 3.0 - Attribution, no derivatives" },
  { value: "http://creativecommons.org/licenses/by-nc/3.0/", label: "CC BY-NC 3.0 - Attribution, non-commercial" },
  { value: "http://creativecommons.org/licenses/by-nc-sa/3.0/", label: "CC BY-NC-SA 3.0 - Attribution, non-commercial, share alike" },
  { value: "http://creativecommons.org/licenses/by-nc-nd/3.0/", label: "CC BY-NC-ND 3.0 - Attribution, non-commercial, no derivatives" },
  { value: "http://rightsstatements.org/vocab/InC/1.0/", label: "In Copyright" },
  { value: "http://rightsstatements.org/vocab/InC-EDU/1.0/", label: "In Copyright - Educational use permitted" },
  { value: "http://rightsstatements.org/vocab/NoC-NC/1.0/", label: "No Copyright - Non-commercial use only" },
  { value: "http://rightsstatements.org/vocab/NoC-OKLR/1.0/", label: "No Copyright - Other known legal restrictions" },
  { value: "http://rightsstatements.org/vocab/CNE/1.0/", label: "Copyright not evaluated" },
  { value: "http://rightsstatements.org/vocab/UND/1.0/", label: "Copyright undetermined" },
]

/** Place.role. */
export const PLACE_ROLES: Option[] = [
  { value: "findspot", label: "Found at" },
  { value: "currentLocation", label: "Kept at" },
  { value: "depicted", label: "Shown in the object" },
]

/** The label of a value, or the value itself when the list does not know it. */
export function labelOf(options: Option[], value: string | null | undefined): string {
  if (!value) return ''
  return options.find((o) => o.value === value)?.label ?? value
}

const SOURCES: Record<string, string> = {
  eccch: 'ECCCH',
  europeana: 'Europeana',
  partner: 'Partner',
  local: 'UNICHE Repository',
}

/** Where an asset originally comes from, for people. */
export function sourceLabel(source: string | null | undefined): string {
  return source ? (SOURCES[source] ?? source) : ''
}
