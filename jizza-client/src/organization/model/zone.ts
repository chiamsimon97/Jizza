/**
 * Times from the server are instants. They are shown in the viewer's zone, and the organization's time is put
 * beside it when the two zones tell a different time (spec 2.9).
 */

export interface ZonedText {
  /** The time in the viewer's zone: "Tue 1 Dec, 07:00". */
  local: string
  /** The organization's time, only when it differs: "Tue 1 Dec, 17:30 IST". */
  org: string | null
  /** Both, in a line: "Tue 1 Dec, 07:00 (17:30 IST in the organization)". */
  text: string
}

export const viewerZone = () => Intl.DateTimeFormat().resolvedOptions().timeZone

const base: Intl.DateTimeFormatOptions = {
  weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
}

const dayOnly: Intl.DateTimeFormatOptions = { weekday: 'short', day: 'numeric', month: 'short' }
const timeOnly: Intl.DateTimeFormatOptions = { hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZoneName: 'short' }

function format(date: Date, timeZone: string | undefined, locale: string | undefined, withZone: boolean, parts: Intl.DateTimeFormatOptions = base): string | null {
  try {
    return new Intl.DateTimeFormat(locale, { ...parts, timeZone, ...(withZone ? { timeZoneName: 'short' } : {}) })
      .format(date).replace(/\u202f/g, ' ')
  } catch {
    return null
  }
}

/**
 * An instant for the viewer, with the organization's time beside it when the zones differ. An unknown zone
 * name is left out rather than failing; an instant that is not a date comes back as it was.
 */
export function zonedText(iso: string, opts: { orgZone?: string | null; viewer?: string; locale?: string } = {}): ZonedText {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return { local: iso, org: null, text: iso }
  const viewer = opts.viewer ?? viewerZone()
  const local = format(date, viewer, opts.locale, false) ?? date.toISOString()
  const orgZone = opts.orgZone?.trim()
  if (!orgZone || orgZone === viewer) return { local, org: null, text: local }
  const orgBare = format(date, orgZone, opts.locale, false)
  const orgShown = format(date, orgZone, opts.locale, true)
  if (orgBare === null || orgShown === null || orgBare === local) return { local, org: null, text: local }
  const sameDay = format(date, orgZone, opts.locale, false, dayOnly) === format(date, viewer, opts.locale, false, dayOnly)
  const orgTime = sameDay ? format(date, orgZone, opts.locale, false, timeOnly) ?? orgShown : orgShown
  return { local, org: orgShown, text: `${local} (${orgTime} in the organization)` }
}

/** The time in a line, for places with no room for the two parts. */
export const whenInZone = (iso: string | null | undefined, opts?: Parameters<typeof zonedText>[1]) =>
  iso ? zonedText(iso, opts).text : ''
