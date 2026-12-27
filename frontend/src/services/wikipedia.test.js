import { vi } from 'vitest'
import { playerOverview, shortIntro } from './wikipedia.js'

const answer = (body) => Promise.resolve({ ok: true, json: () => Promise.resolve(body) })
const file = (extmetadata) => ({ query: { pages: [{ imageinfo: [{ descriptionurl: 'https://commons.wikimedia.org/wiki/File:K.jpg', extmetadata }] }] } })

function wikipedia(image) {
  vi.stubGlobal('fetch', vi.fn((url) => {
    const p = new URL(url).searchParams
    if (p.get('list') === 'search') return answer({ query: { search: p.get('srsearch').endsWith('=253802') ? [{ title: 'Q213854' }] : [] } })
    if (p.get('action') === 'wbgetentities') return answer({ entities: { Q213854: { sitelinks: { enwiki: { title: 'Virat Kohli' } } } } })
    if (p.get('prop') === 'imageinfo') return answer(image)
    return answer({ query: { pages: [{ title: 'Virat Kohli', extract: 'Virat Kohli is a cricketer.\nMore.', fullurl: 'https://en.wikipedia.org/wiki/Virat_Kohli',
      pageimage: 'K.jpg', thumbnail: { source: 'https://upload.wikimedia.org/k.jpg' } }] } })
  }))
}

describe('wikipedia', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('finds the article by ESPNcricinfo id and credits the photo as plain text', async () => {
    wikipedia(file({ Artist: { value: '<a href="x">Jane <b>Doe</b></a>' }, LicenseShortName: { value: 'CC BY-SA 4.0' }, LicenseUrl: { value: 'https://creativecommons.org/licenses/by-sa/4.0' } }))
    const o = await playerOverview('253802')
    expect(o).toMatchObject({ title: 'Virat Kohli', intro: 'Virat Kohli is a cricketer.' })
    expect(o.photo).toMatchObject({ author: 'Jane Doe', licence: 'CC BY-SA 4.0' })
  })

  it('leaves the photo out when its licence is unknown or not free', async () => {
    wikipedia(file({ Artist: { value: 'X' } }))
    expect((await playerOverview('253802')).photo).toBeNull()
    wikipedia(file({ LicenseShortName: { value: 'Fair use' }, NonFree: { value: 'true' } }))
    expect((await playerOverview('253802')).photo).toBeNull()
  })

  it('answers null without an id or an article', async () => {
    wikipedia({})
    expect(await playerOverview(null)).toBeNull()
    expect(fetch).not.toHaveBeenCalled()
    expect(await playerOverview('1')).toBeNull()
  })

  it('cuts long introductions after a sentence', () => {
    const text = `${'A sentence here. '.repeat(50)}`
    expect(shortIntro(text).length).toBeLessThanOrEqual(600)
    expect(shortIntro(text)).toMatch(/here\.$/)
  })
})
