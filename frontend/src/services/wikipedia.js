/**
 * Player introductions from Wikipedia, fetched by the fan's browser (free, no key, nothing stored on our side).
 * The article is found through the player's ESPNcricinfo id on Wikidata, never by name, so two cricketers who
 * share a name cannot be mixed up. Text is CC BY-SA 4.0: always show it with a link to the article.
 */
const WIKIDATA = 'https://www.wikidata.org/w/api.php'
const WIKIPEDIA = 'https://en.wikipedia.org/w/api.php'
const MAX_INTRO = 600

async function call(api, params) {
  const query = new URLSearchParams({ format: 'json', formatversion: '2', origin: '*', ...params })
  const res = await fetch(`${api}?${query}`, { signal: AbortSignal.timeout(10000) })
  if (!res.ok) throw new Error(`Wikipedia answered ${res.status}`)
  const body = await res.json()
  if (body.error) throw new Error(body.error.info)
  return body
}

/** First paragraph, cut after a whole sentence when it is long. */
export function shortIntro(text) {
  const first = (text ?? '').split('\n').map((p) => p.trim()).find(Boolean) ?? ''
  if (first.length <= MAX_INTRO) return first
  const cut = first.slice(0, MAX_INTRO)
  const end = cut.lastIndexOf('. ')
  return end > 150 ? cut.slice(0, end + 1) : `${cut.slice(0, cut.lastIndexOf(' '))}…`
}

/** Commons gives credits as HTML; only its text is used. */
const plainText = (html) => new DOMParser().parseFromString(html ?? '', 'text/html').body.textContent.trim().replace(/\s+/g, ' ')

const httpsOnly = (url) => (url?.startsWith('//') ? `https:${url}` : url?.startsWith('https://') ? url : null)

/** The photo with its author and licence, or null when either the photo or a free licence is missing. */
async function freePhoto(page) {
  if (!page.thumbnail || !page.pageimage) return null
  const info = await call(WIKIPEDIA, {
    action: 'query', titles: `File:${page.pageimage}`, prop: 'imageinfo', iiprop: 'url|extmetadata',
    iiextmetadatafilter: 'Artist|LicenseShortName|LicenseUrl|NonFree', iiextmetadatalanguage: 'en',
  })
  const image = info.query?.pages?.[0]?.imageinfo?.[0]
  const meta = image?.extmetadata
  const licence = plainText(meta?.LicenseShortName?.value)
  const pageUrl = httpsOnly(image?.descriptionurl)
  if (!licence || !pageUrl || meta.NonFree) return null
  return {
    src: page.thumbnail.source, licence, licenceUrl: httpsOnly(meta.LicenseUrl?.value), pageUrl,
    author: plainText(meta.Artist?.value) || 'Unknown author',
  }
}

/** @returns {Promise<{title, intro, url, photo} | null>} null when Wikipedia has no article for this player */
export async function playerOverview(cricinfoId) {
  if (!/^\d+$/.test(cricinfoId ?? '')) return null
  const found = await call(WIKIDATA, { action: 'query', list: 'search', srsearch: `haswbstatement:P2697=${cricinfoId}`, srlimit: '1' })
  const item = found.query?.search?.[0]?.title
  if (!item) return null
  const links = await call(WIKIDATA, { action: 'wbgetentities', ids: item, props: 'sitelinks', sitefilter: 'enwiki' })
  const title = links.entities?.[item]?.sitelinks?.enwiki?.title
  if (!title) return null
  const article = await call(WIKIPEDIA, {
    action: 'query', titles: title, redirects: '1', prop: 'extracts|info|pageimages', exintro: '1', explaintext: '1',
    inprop: 'url', piprop: 'thumbnail|name', pithumbsize: '320', pilicense: 'free',
  })
  const page = article.query?.pages?.[0]
  const intro = shortIntro(page?.extract)
  if (!intro) return null
  const photo = await freePhoto(page).catch(() => null) // the text is still useful without it
  return { title: page.title, intro, url: page.fullurl, photo }
}
