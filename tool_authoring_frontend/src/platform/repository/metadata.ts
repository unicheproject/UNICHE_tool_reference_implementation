// The export form edits a "draft": the Repository's metadata object flattened into plain lists and
// strings, so that every input has something to bind to. toMetadata() turns the draft back into
// the object the Repository accepts, leaving out everything the user left empty ("send only what
// you know", as the Repository's documentation puts it).
import type { AssetMetadata, LocalizedText } from './api'

export interface MetadataDraft {
  /** Fixed: the Repository type of the asset's kind. */
  type: string
  titles: LocalizedText[]
  descriptions: LocalizedText[]
  subjects: { label: string; uri: string }[]
  /** Free tags, typed as one comma-separated line. */
  keywords: string
  creators: { name: string; role: string; uri: string }[]
  places: { role: string; name: string; uri: string; lat: string; lon: string }[]
  dates: { raw: string; from: string; to: string }[]
  periods: { label: string; uri: string }[]
  copyrightStatement: string
  license: string
}

export function emptyDraft(type: string, title: string): MetadataDraft {
  return {
    type,
    titles: [{ lang: 'en', value: title }],
    descriptions: [],
    subjects: [],
    keywords: '',
    creators: [],
    places: [],
    dates: [],
    periods: [],
    copyrightStatement: '',
    license: '',
  }
}

const text = (value: string) => value.trim()

/** Copies the filled optional fields of a row; an empty one is not sent at all. */
function optional<T extends object>(target: T, fields: Record<string, string>): T {
  for (const [name, value] of Object.entries(fields)) {
    if (text(value)) {
      ;(target as Record<string, unknown>)[name] = text(value)
    }
  }
  return target
}

const localized = (entries: LocalizedText[]): LocalizedText[] =>
  entries.filter((e) => text(e.value)).map((e) => ({ lang: e.lang || 'und', value: text(e.value) }))

export function toMetadata(draft: MetadataDraft): AssetMetadata {
  const metadata: AssetMetadata = { identity: { type: draft.type, title: localized(draft.titles) } }
  const identity = metadata.identity

  const descriptions = localized(draft.descriptions)
  if (descriptions.length) identity.description = descriptions

  const subjects = draft.subjects.filter((s) => text(s.label) && text(s.uri))
  if (subjects.length) identity.subjects = subjects.map((s) => ({ label: text(s.label), uri: text(s.uri) }))

  const keywords = draft.keywords.split(',').map(text).filter(Boolean)
  if (keywords.length) identity.keywords = keywords

  const creators = draft.creators.filter((c) => text(c.name))
  if (creators.length) {
    identity.creators = creators.map((c) => optional({ name: text(c.name) }, { role: c.role, uri: c.uri }))
  }

  const places = draft.places.filter((p) => text(p.name))
  if (places.length) {
    metadata.place = {
      places: places.map((p) => {
        const place: NonNullable<NonNullable<AssetMetadata['place']>['places']>[number] = optional(
          { role: p.role, name: text(p.name) },
          { uri: p.uri },
        )
        // Coordinates only as a pair of numbers.
        const lat = Number(p.lat)
        const lon = Number(p.lon)
        if (text(p.lat) && text(p.lon) && Number.isFinite(lat) && Number.isFinite(lon)) {
          place.lat = lat
          place.lon = lon
        }
        return place
      }),
    }
  }

  const dates = draft.dates.filter((d) => text(d.raw))
  const periods = draft.periods.filter((p) => text(p.label))
  if (dates.length || periods.length) {
    metadata.time = {}
    if (dates.length) {
      metadata.time.dates = dates.map((d) => optional({ raw: text(d.raw) }, { from: d.from, to: d.to }))
    }
    if (periods.length) {
      metadata.time.periods = periods.map((p) => optional({ label: text(p.label) }, { uri: p.uri }))
    }
  }

  const rights = optional({}, { copyrightStatement: draft.copyrightStatement, license: draft.license })
  if (Object.keys(rights).length) metadata.rights = rights

  return metadata
}

/** A title is a list, one per language. Where one line is needed: English, otherwise the first. */
export function oneTitle(metadata: AssetMetadata | null): string {
  const titles = metadata?.identity?.title ?? []
  return (titles.find((t) => t.lang === 'en') ?? titles[0])?.value ?? 'Untitled'
}
