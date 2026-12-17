// End-to-end check of the running stack, in a real browser, against the LIVE UNICHE IdP and
// Catalogue. It signs in as two real users and walks through everything the tool does:
//
//   admin    organisations → organisation → create/open the test project → rename → image →
//            description → assets → publish → the anonymous experience app → unpublish → deep link
//   curator  sees the shared project, edits description and assets, and is refused everything
//            reserved for managers, in the UI and at the API
//
// It writes to the live Catalogue: it creates ONE project, named below, in E2E_ORGANISATION, and
// reuses it on every run. It never deletes it and never touches another project. Remove the
// project in the Portal when it is no longer wanted.
//
// Run with `make e2e` after `make up`. Credentials come from .env.e2e.local.
import { readFileSync } from 'node:fs'
import http from 'node:http'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { chromium } from 'playwright-core'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..')

function readEnv(file) {
  const values = {}
  for (const line of readFileSync(resolve(root, file), 'utf8').split('\n')) {
    const match = line.match(/^([A-Z0-9_]+)=(.*)$/)
    if (match) values[match[1]] = match[2].replace(/^"(.*)"$/, '$1')
  }
  return values
}

const env = { ...readEnv('.env'), ...readEnv('.env.e2e.local') }
// Two switches may also come from the command line, for a single run:
//   E2E_REPOSITORY_EXPORT=1    also export to the live Repository (leaves an asset there)
//   E2E_SCREENSHOT_DIR=<dir>   save a picture of each popup, to look at the layout
for (const name of ['E2E_REPOSITORY_EXPORT', 'E2E_SCREENSHOT_DIR']) {
  if (process.env[name]) env[name] = process.env[name]
}
for (const name of ['E2E_ADMIN_USER', 'E2E_ADMIN_PASSWORD', 'E2E_CURATOR_USER', 'E2E_CURATOR_PASSWORD', 'E2E_ORGANISATION']) {
  if (!env[name]) throw new Error(`${name} is not set in .env.e2e.local`)
}

const suffix = env.URL_PORT_SUFFIX ?? ''
const AUTHORING = `http://${env.AUTHORING_HOST}${suffix}`
const EXPERIENCE = `http://${env.EXPERIENCE_HOST}${suffix}`
const CATALOGUE = `${env.CATALOGUE_BASE_URL}/api/v1`
const ISSUER = `${env.IDP_URL}/realms/${env.IDP_REALM}`

const PROJECT_NAME = 'Ref-impl e2e test'
const PROJECT_SLUG = 'ref-impl-e2e-test'

// A real, minimal PNG (1×1, red) and a second one (1×1, blue), so replacing is visible in bytes.
const RED_PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFBQIAX8jx0gAAAABJRU5ErkJggg==', 'base64')
const BLUE_PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPj/HwADBwIAMCbHYQAAAABJRU5ErkJggg==', 'base64')
const png = (name, buffer) => ({ name, mimeType: 'image/png', buffer })

let failures = 0
function check(description, ok, detail = '') {
  console.log(`  ${ok ? 'ok   ' : 'FAIL '} ${description}${ok || !detail ? '' : ` (${detail})`}`)
  if (!ok) failures++
}
const step = (title) => console.log(`\n${title}`)
const visible = (page, testId) => page.getByTestId(testId).isVisible()
const count = (page, testId) => page.getByTestId(testId).count()

/** Signs in through the IdP's own login page and waits until the app is back, signed in. */
async function signIn(page, username, password) {
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.waitForURL((url) => url.href.startsWith(ISSUER))
  await page.fill('#username', username)
  await page.fill('#password', password)
  await page.click('#kc-login')
  await page.waitForURL((url) => url.href.startsWith(AUTHORING))
  await page.getByTestId('signed-in').waitFor()
}

/**
 * True once every element matching the selector is, or contains, an <img> that loaded real pixels.
 * It waits, because an image behind a protected route appears only after its bytes were fetched.
 */
function imagesLoaded(page, selector) {
  return page
    .waitForFunction(
      (css) => {
        const nodes = [...document.querySelectorAll(css)]
        return (
          nodes.length > 0 &&
          nodes.every((node) => {
            const img = node.tagName === 'IMG' ? node : node.querySelector('img')
            return img && img.complete && img.naturalWidth > 0
          })
        )
      },
      selector,
      { timeout: 10_000 },
    )
    .then(() => true, () => false)
}

const byTestId = (testId) => `[data-testid="${testId}"]`

/**
 * Keys in web storage that could hold a secret. The router keeps scroll positions in
 * sessionStorage, which is fine; a token, or anything of keycloak-js, would not be.
 */
const secretsInStorage = (page) =>
  page.evaluate(() =>
    [localStorage, sessionStorage].flatMap((storage) =>
      Object.keys(storage).filter((key) => !key.startsWith('vue-router:') || /eyJ[A-Za-z0-9_-]{10,}\./.test(storage.getItem(key))),
    ),
  )

/** Chooses files in a file input and waits for the backend's answer to the upload(s). */
async function upload(page, testId, files, path) {
  const list = Array.isArray(files) ? files : [files]
  let pending = list.length
  const answered = page.waitForResponse(
    (response) => response.request().method() === 'POST' && new URL(response.url()).pathname.endsWith(path) && --pending === 0,
  )
  await page.getByTestId(testId).setInputFiles(files)
  return answered
}

/** Adds assets through the "Add asset" popup, from the computer, and waits for the popup to close. */
async function uploadFromComputer(page, files, { kind, thumbnail } = {}) {
  await page.getByTestId('asset-add').click()
  await page.getByTestId('add-from-computer').click()
  if (kind) await page.getByTestId('asset-kind').selectOption(kind)
  await page.getByTestId('asset-input').setInputFiles(files)
  if (thumbnail) await page.getByTestId('asset-thumbnail-input').setInputFiles(thumbnail)
  await page.getByTestId('asset-upload-submit').click()
  await page.getByTestId('modal').waitFor({ state: 'detached' })
}

/** Opens the "Add asset" popup on its Repository search and runs one search. */
async function searchRepository(page, query, kind) {
  if ((await count(page, 'modal')) === 0) {
    await page.getByTestId('asset-add').click()
    await page.getByTestId('add-from-repository').click()
  }
  if (kind) await page.getByTestId('repository-kind').selectOption(kind)
  await page.getByTestId('repository-query').fill(query)
  const answered = page.waitForResponse((response) => new URL(response.url()).pathname.endsWith('/repository/assets'))
  await page.getByTestId('repository-search').click()
  await answered
  await page.locator('[data-testid="repository-results"], [data-testid="repository-empty"]').first().waitFor()
}

const shot = (page, name) =>
  env.E2E_SCREENSHOT_DIR ? page.screenshot({ path: `${env.E2E_SCREENSHOT_DIR}/${name}.png` }) : Promise.resolve()

const assetCount = (page, n) =>
  page.waitForFunction((expected) => document.querySelectorAll('[data-testid="assets"] li').length === expected, n)

/** Clicks and waits for the backend's answer to the given method. */
async function clickAndWait(page, locator, method) {
  const answered = page.waitForResponse((response) => response.request().method() === method)
  await locator.click()
  return answered
}

/**
 * A call to the tool backend from this script. Node does not resolve *.localhost names the way
 * browsers do, so the request goes to 127.0.0.1 with the public hostname in the Host header, which
 * is what Traefik routes on. Answers {status, body: Buffer, json()}.
 */
function api(method, path, { token, json, file } = {}) {
  const headers = { Host: env.AUTHORING_API_HOST + suffix }
  let payload
  if (token) headers.Authorization = `Bearer ${token}`
  if (json !== undefined) {
    payload = Buffer.from(JSON.stringify(json))
    headers['Content-Type'] = 'application/json'
  } else if (file) {
    const boundary = `e2e${Date.now()}`
    payload = Buffer.concat([
      Buffer.from(`--${boundary}\r\nContent-Disposition: form-data; name="file"; filename="${file.name}"\r\nContent-Type: ${file.mimeType}\r\n\r\n`),
      file.buffer,
      Buffer.from(`\r\n--${boundary}--\r\n`),
    ])
    headers['Content-Type'] = `multipart/form-data; boundary=${boundary}`
  }
  if (payload) headers['Content-Length'] = payload.length
  return new Promise((done, fail) => {
    const request = http.request(
      { host: '127.0.0.1', port: suffix ? Number(suffix.slice(1)) : 80, method, path: `/api/v1${path}`, headers },
      (response) => {
        const chunks = []
        response.on('data', (chunk) => chunks.push(chunk))
        response.on('end', () => {
          const body = Buffer.concat(chunks)
          done({ status: response.statusCode, body, json: () => JSON.parse(body.toString()) })
        })
      },
    )
    request.on('error', fail)
    request.end(payload)
  })
}

/** A token for direct API calls, from the realm's development client (password grant). */
async function tokenFor(username, password) {
  const response = await fetch(`${ISSUER}/protocol/openid-connect/token`, {
    method: 'POST',
    body: new URLSearchParams({ grant_type: 'password', client_id: 'dev-cli', username, password, scope: 'openid' }),
  })
  if (!response.ok) throw new Error(`No token for ${username}: ${response.status}`)
  return (await response.json()).access_token
}

const bearer = (token) => ({ Authorization: `Bearer ${token}` })
const jsonCall = (url, token, method, body) =>
  fetch(url, { method, headers: { ...bearer(token), 'Content-Type': 'application/json' }, body: JSON.stringify(body) })

/** Shares the test project with the curator through the Catalogue, unless it already is. */
async function ensureCuratorMembership(projectId, adminToken, curatorToken) {
  const authorization = await (await fetch(`${CATALOGUE}/me/authorization`, { headers: bearer(curatorToken) })).json()
  if (authorization.projectMemberships.some((membership) => membership.projectId === projectId)) return 'already a curator'
  const invitation = await jsonCall(`${CATALOGUE}/projects/${projectId}/invitations`, adminToken, 'POST', { email: env.E2E_CURATOR_USER })
  if (!invitation.ok) throw new Error(`Invitation failed: ${invitation.status} ${await invitation.text()}`)
  const accepted = await jsonCall(`${CATALOGUE}/invitations/accept`, curatorToken, 'POST', { token: (await invitation.json()).token })
  if (!accepted.ok) throw new Error(`Accepting the invitation failed: ${accepted.status} ${await accepted.text()}`)
  return 'invited and accepted'
}

const browser = await chromium.launch({ executablePath: env.E2E_CHROMIUM || undefined, args: ['--no-sandbox'] })
let projectId

try {
  // ------------------------------------------------------------------ admin
  step('Admin: sign in and choose an organisation')
  const adminContext = await browser.newContext()
  const admin = await adminContext.newPage()
  const adminErrors = []
  admin.on('pageerror', (error) => adminErrors.push(String(error)))
  await admin.goto(AUTHORING)
  await admin.getByTestId('signed-out').waitFor()
  check('signed out, the app shows the sign-in gate', true)
  await signIn(admin, env.E2E_ADMIN_USER, env.E2E_ADMIN_PASSWORD)
  await admin.getByTestId('organisations').waitFor()
  check('after login the address is clean', admin.url() === `${AUTHORING}/`, admin.url())
  const organisationCard = admin.getByTestId('organisations').getByRole('link', { name: new RegExp(env.E2E_ORGANISATION) })
  check(`organisation "${env.E2E_ORGANISATION}" is offered`, (await organisationCard.count()) === 1)
  check('no token in web storage', (await secretsInStorage(admin)).length === 0, (await secretsInStorage(admin)).join(', '))

  step('Admin: organisation page')
  await organisationCard.click()
  await admin.getByTestId('organisation-name').waitFor()
  check('organisation name is shown', (await admin.getByTestId('organisation-name').innerText()) === env.E2E_ORGANISATION)
  if (await count(admin, 'organisation-image')) {
    check('organisation image loads through the backend', await imagesLoaded(admin, byTestId('organisation-image')))
  } else {
    console.log('  --    the organisation has no image in the Catalogue; nothing to show')
  }
  check('a manager is offered "New project"', await visible(admin, 'new-project'))

  step('Admin: create or open the test project')
  const existing = admin.getByTestId('projects').getByRole('link', { name: PROJECT_NAME, exact: true })
  if ((await count(admin, 'projects')) && (await existing.count())) {
    console.log('  --    the test project exists already; reusing it')
    await existing.click()
  } else {
    await admin.getByTestId('new-project').click()
    await admin.getByTestId('new-project-name').fill(PROJECT_NAME)
    check('the slug is derived from the title', (await admin.getByTestId('new-project-slug').inputValue()) === PROJECT_SLUG)
    await admin.getByTestId('new-project-description').fill('Created by the end-to-end test.')
    await admin.getByTestId('new-project-submit').click()
  }
  await admin.waitForURL(/\/projects\/[0-9a-f-]{36}$/)
  projectId = admin.url().split('/').pop()
  await admin.getByTestId('project-title').waitFor()
  check('project page opens', (await admin.getByTestId('project-title').innerText()) === PROJECT_NAME)
  // Start from a known state, whatever an earlier run left behind: unpublished, no image, no assets.
  await admin.locator('[data-testid="assets"], [data-testid="no-assets"]').waitFor()
  if ((await admin.getByTestId('publication-state').innerText()) === 'Published') {
    await clickAndWait(admin, admin.getByTestId('publication-toggle'), 'PUT')
    await admin.getByText('Not published').waitFor()
  }
  if (await count(admin, 'project-image-remove')) {
    await admin.getByTestId('project-image-remove').click()
    await admin.getByTestId('no-project-image').waitFor()
  }
  while (await count(admin, 'asset-remove')) {
    const before = await count(admin, 'asset-remove')
    await clickAndWait(admin, admin.getByTestId('asset-remove').first(), 'DELETE')
    await admin.waitForFunction((n) => document.querySelectorAll('[data-testid="asset-remove"]').length < n, before)
  }
  check('starts unpublished, without image and assets', (await count(admin, 'no-assets')) === 1 && (await count(admin, 'no-project-image')) === 1)

  step('Admin: rename (the title lives in the Catalogue)')
  await admin.getByTestId('title-edit').click()
  await admin.getByTestId('title-input').fill(`${PROJECT_NAME} renamed`)
  await admin.getByTestId('title-save').click()
  await admin.getByText(`${PROJECT_NAME} renamed`, { exact: true }).waitFor()
  const adminToken = await tokenFor(env.E2E_ADMIN_USER, env.E2E_ADMIN_PASSWORD)
  const inCatalogue = await (await fetch(`${CATALOGUE}/projects/${projectId}`, { headers: bearer(adminToken) })).json()
  check('the Catalogue has the new name', inCatalogue.name === `${PROJECT_NAME} renamed`, inCatalogue.name)
  check('the project belongs to this tool in the Catalogue', inCatalogue.tool.slug === env.TOOL_SLUG, inCatalogue.tool.slug)
  await admin.getByTestId('title-edit').click()
  await admin.getByTestId('title-input').fill(PROJECT_NAME)
  await admin.getByTestId('title-save').click()
  await admin.getByText(PROJECT_NAME, { exact: true }).first().waitFor()
  check('renamed back', (await admin.getByTestId('project-title').innerText()) === PROJECT_NAME)

  step('Admin: image (the image lives in the Catalogue)')
  await upload(admin, 'project-image-input', png('cover.png', RED_PNG), '/image')
  check('the uploaded image is shown', await imagesLoaded(admin, byTestId('project-image')))
  const catalogueImage = await fetch(`${CATALOGUE}/projects/${projectId}/image`, { headers: bearer(adminToken) })
  check('the Catalogue serves the same bytes', Buffer.from(await catalogueImage.arrayBuffer()).equals(RED_PNG))
  await admin.getByTestId('project-image-remove').click()
  await admin.getByTestId('no-project-image').waitFor()
  check('the image can be removed', true)
  await upload(admin, 'project-image-input', png('cover.png', BLUE_PNG), '/image')
  check('and uploaded again', await imagesLoaded(admin, byTestId('project-image')))
  await admin.getByTestId('project-image-input').setInputFiles({ name: 'notes.png', mimeType: 'image/png', buffer: Buffer.from('not an image') })
  await admin.getByTestId('error').waitFor()
  check('a file that is not an image is refused', (await admin.getByTestId('error').innerText()).includes('PNG, JPEG and WebP'))

  step('Admin: description (lives in the tool)')
  const description = `Line one of the description.\nWritten at ${new Date().toISOString()}.`
  await admin.getByTestId('description-input').fill(description)
  await admin.getByTestId('description-save').click()
  await admin.getByTestId('description-saved').waitFor()
  await admin.reload()
  await admin.getByTestId('project-title').waitFor()
  check('reload keeps the user signed in (silent SSO)', await visible(admin, 'signed-in'))
  check('the description survived the reload', (await admin.getByTestId('description-input').inputValue()) === description)

  step('Admin: assets (live in the tool)')
  await uploadFromComputer(admin, [png('first.png', RED_PNG), png('second.png', BLUE_PNG)])
  await assetCount(admin, 2)
  check('two assets uploaded and shown', await imagesLoaded(admin, '[data-testid="assets"] li'))
  await clickAndWait(admin, admin.getByTestId('asset-remove').first(), 'DELETE')
  await admin.waitForFunction(() => document.querySelectorAll('[data-testid="assets"] li').length === 1)
  check('one asset removed', true)
  check('an uploaded asset offers the export, not the Repository info', (await count(admin, 'asset-export')) === 1 && (await count(admin, 'asset-repository-info')) === 0)

  step('Admin: import from the UNICHE Repository (read-only there)')
  await searchRepository(admin, 'ink bottle')
  check('"ink bottle" is a 3D model: nothing among the images', (await count(admin, 'repository-empty')) === 1)
  await searchRepository(admin, 'ink bottle', '3d')
  check('as a 3D model it is found, with a preview', (await admin.locator('[data-testid="repository-results"] li').count()) === 1 && (await imagesLoaded(admin, '[data-testid="repository-results"] li')))
  await shot(admin, 'search')
  await admin.getByTestId('repository-import').first().click()
  await admin.getByTestId('repository-added').waitFor()
  check('the popup stays open and says under which name the asset was added', (await admin.getByTestId('repository-added').innerText()).includes('Added to this project as'))
  await admin.getByTestId('add-asset-cancel').click()
  await admin.getByTestId('modal').waitFor({ state: 'detached' })
  await assetCount(admin, 2)
  check('a 3D asset was added, shown by its thumbnail', (await admin.locator('[data-testid="assets"] li[data-kind="3d"][data-linked="imported"]').count()) === 1 && (await imagesLoaded(admin, '[data-testid="assets"] li')))

  await admin.getByTestId('asset-repository-info').click()
  await admin.getByTestId('repository-metadata').waitFor()
  check('the info popup reads the metadata from the Repository', (await admin.getByTestId('repository-metadata').innerText()).includes('Ink Bottle'))
  check('and says where the copy came from', (await admin.getByTestId('repository-link').innerText()).startsWith('Imported from'))
  check('and shows the attribution saved with the copy', (await admin.getByTestId('saved-attribution').innerText()).includes('Ink Bottle'))
  await shot(admin, 'info')
  await admin.getByTestId('repository-info-close').click()
  await admin.getByTestId('modal').waitFor({ state: 'detached' })

  await searchRepository(admin, 'milkmaid')
  await admin.getByTestId('repository-import').first().click()
  await admin.getByTestId('repository-added').waitFor()
  await admin.getByTestId('add-asset-cancel').click()
  await admin.getByTestId('modal').waitFor({ state: 'detached' })
  await assetCount(admin, 3)
  check('an image is imported too, with its attribution', (await count(admin, 'asset-attribution')) === 2 && (await imagesLoaded(admin, '[data-testid="assets"] li')))
  await searchRepository(admin, 'milkmaid')
  await shot(admin, 'assets')
  check('a second copy is not offered', (await admin.getByTestId('repository-here').innerText()).includes('Already in this project') && (await count(admin, 'repository-import')) === 0)
  await admin.getByTestId('add-asset-cancel').click()
  await admin.getByTestId('modal').waitFor({ state: 'detached' })

  const listed = (await api('GET', `/projects/${projectId}/assets`, { token: adminToken })).json()
  const model = listed.find((asset) => asset.kind === '3d')
  check('the link is recorded with the Repository asset id', Boolean(model?.repository?.assetId) && model.repository.direction === 'imported')
  await clickAndWait(admin, admin.locator('[data-testid="assets"] li[data-kind="3d"]').getByTestId('asset-remove'), 'DELETE')
  await assetCount(admin, 2)
  await searchRepository(admin, 'ink bottle', '3d')
  check('removing the copy left the Repository asset alone: it can be imported again', (await count(admin, 'repository-import')) === 1)
  await admin.getByTestId('add-asset-cancel').click()
  await admin.getByTestId('modal').waitFor({ state: 'detached' })

  // An export creates an asset in the live Repository that this tool cannot delete, so it runs
  // only when asked for: E2E_REPOSITORY_EXPORT=1 in .env.e2e.local.
  if (env.E2E_REPOSITORY_EXPORT === '1') {
    step('Admin: export to the UNICHE Repository (creates a private asset there)')
    await admin.getByTestId('asset-export').click()
    await admin.getByTestId('export-title').fill('Ref-impl e2e test asset (safe to delete)')
    check('visibility starts as private', await admin.getByTestId('export-private').isChecked())
    await shot(admin, 'export')
    check('the button says what will happen', (await admin.getByTestId('export-submit').innerText()) === 'Export as private')
    await admin.getByTestId('export-submit').click()
    await admin.getByTestId('export-done').waitFor({ timeout: 150_000 })
    check('the outcome shows what the Repository recorded', (await admin.getByTestId('export-done-title').innerText()) === 'Ref-impl e2e test asset (safe to delete)' && (await admin.getByTestId('export-done-visibility').innerText()) === 'Private')
    await admin.getByTestId('export-close').click()
    await admin.getByTestId('modal').waitFor({ state: 'detached' })
    await admin.locator('[data-testid="assets"] li[data-linked="exported"]').waitFor()
    check('the exported asset is linked', (await count(admin, 'asset-export')) === 0)
    const exported = (await api('GET', `/projects/${projectId}/assets`, { token: adminToken })).json().find((asset) => asset.repository?.direction === 'exported')
    const info = (await api('GET', `/projects/${projectId}/assets/${exported.id}/repository`, { token: adminToken })).json()
    check('and readable at the Repository, as private', info.available === true && info.visibility === 'private')
    console.log(`  note  Repository asset ${info.assetId}; the Repository names the exporter as owner: ${info.ownedByYou}`)
  } else {
    console.log('\nExport to the Repository: skipped (set E2E_REPOSITORY_EXPORT=1 to run it; it leaves an asset there)')
  }

  step('Audience: the experience app before publishing')
  const audienceContext = await browser.newContext()
  const audience = await audienceContext.newPage()
  const audienceHosts = new Set()
  audience.on('request', (request) => audienceHosts.add(new URL(request.url()).host))
  await audience.goto(`${EXPERIENCE}/projects/${projectId}`)
  await audience.getByTestId('not-published').waitFor()
  check('an unpublished project is not available to the audience', true)

  step('Admin: publish')
  await clickAndWait(admin, admin.getByTestId('publication-toggle'), 'PUT')
  await admin.getByText('Published', { exact: true }).waitFor()
  check('the project is published', true)

  step('Audience: the experience app after publishing')
  await audience.goto(EXPERIENCE)
  await audience.getByTestId('projects').waitFor()
  const publicCard = audience.getByTestId('projects').getByRole('link', { name: new RegExp(PROJECT_NAME) })
  check('the project is listed', (await publicCard.count()) === 1)
  await publicCard.click()
  await audience.getByTestId('project').waitFor()
  check('title', (await audience.getByTestId('project-title').innerText()) === PROJECT_NAME)
  check('organisation name', (await audience.getByTestId('project-organisation').innerText()) === env.E2E_ORGANISATION)
  check('description, with its line break', (await audience.getByTestId('project-description').innerText()) === description)
  check('image, without a token', await imagesLoaded(audience, byTestId('project-image')))
  check('two assets, without a token', (await audience.locator('[data-testid="assets"] li').count()) === 2 && (await imagesLoaded(audience, '[data-testid="assets"] li')))
  check('the imported one carries its attribution', (await audience.getByTestId('asset-attribution').filter({ hasText: 'The Milkmaid' }).count()) === 1)
  const publicImage = await api('GET', `/public/projects/${projectId}/image`)
  check('the public image is the copy of the Catalogue image', publicImage.body.equals(BLUE_PNG))
  const foreignHosts = [...audienceHosts].filter((host) => ![env.EXPERIENCE_HOST, env.AUTHORING_API_HOST].some((own) => host.startsWith(own)))
  check('the experience app talked only to itself and the API', foreignHosts.length === 0, foreignHosts.join(', '))
  check('the experience app stored nothing of note', (await secretsInStorage(audience)).length === 0)

  // ---------------------------------------------------------------- curator
  step('Curator: membership of the test project (set up through the Catalogue)')
  const curatorToken = await tokenFor(env.E2E_CURATOR_USER, env.E2E_CURATOR_PASSWORD)
  console.log(`  --    ${await ensureCuratorMembership(projectId, adminToken, curatorToken)}`)

  step('Curator: what the UI offers')
  const curatorContext = await browser.newContext()
  const curator = await curatorContext.newPage()
  // Deep link, as the Portal builds it: signed out, through the IdP, and straight to the project.
  await curator.goto(`${AUTHORING}/?project=${projectId}`)
  await signIn(curator, env.E2E_CURATOR_USER, env.E2E_CURATOR_PASSWORD)
  await curator.getByTestId('project-title').waitFor()
  check('the Portal deep link survives the login and opens the project', curator.url() === `${AUTHORING}/projects/${projectId}`, curator.url())
  check('no rename', (await count(curator, 'title-edit')) === 0)
  check('no image controls', (await count(curator, 'project-image-input')) === 0)
  check('no publish control', (await count(curator, 'publication-toggle')) === 0)
  check('the project image is visible to the curator', await imagesLoaded(curator, byTestId('project-image')))
  const curatorDescription = `${description}\nEdited by the curator.`
  await curator.getByTestId('description-input').fill(curatorDescription)
  await curator.getByTestId('description-save').click()
  await curator.getByTestId('description-saved').waitFor()
  check('the curator edits the description', true)
  await uploadFromComputer(curator, png('curator.png', RED_PNG))
  await assetCount(curator, 3)
  check('the curator uploads an asset', true)
  await clickAndWait(curator, curator.getByTestId('asset-remove').last(), 'DELETE')
  await assetCount(curator, 2)
  check('the curator removes an asset', true)
  await curator.goto(AUTHORING)
  await curator.getByTestId('organisations').waitFor()
  await curator.getByTestId('organisations').getByRole('link', { name: new RegExp(env.E2E_ORGANISATION) }).click()
  await curator.getByTestId('projects').waitFor()
  check('the curator is not offered "New project"', (await count(curator, 'new-project')) === 0)
  check('the curator sees only the shared project', (await curator.locator('[data-testid="projects"] li').count()) === 1)

  step('Curator: what the API refuses, whatever the UI shows')
  const orgId = inCatalogue.orgId
  const refused = async (description, method, path, options) => {
    const response = await api(method, path, { token: curatorToken, ...options })
    check(`${description} → 403`, response.status === 403, `${response.status} ${response.body}`)
  }
  await refused('rename', 'PUT', `/projects/${projectId}/title`, { json: { name: 'Hijacked' } })
  await refused('unpublish', 'PUT', `/projects/${projectId}/publication`, { json: { published: false } })
  await refused('replace the image', 'POST', `/projects/${projectId}/image`, { file: png('x.png', RED_PNG) })
  await refused('remove the image', 'DELETE', `/projects/${projectId}/image`)
  await refused('create a project', 'POST', `/organisations/${orgId}/projects`, { json: { name: 'Curator project', slug: 'curator-project' } })
  check('without a token → 401', (await api('GET', `/projects/${projectId}`)).status === 401)
  const after = await (await fetch(`${CATALOGUE}/projects/${projectId}`, { headers: bearer(adminToken) })).json()
  check('the project is unchanged in the Catalogue', after.name === PROJECT_NAME && after.hasImage === true)
  const stillPublic = await api('GET', `/public/projects/${projectId}`)
  check('and still published', stillPublic.status === 200)
  check("with the curator's description", stillPublic.json().description === curatorDescription)

  // ------------------------------------------------------------- wrap up
  step('Admin: unpublish')
  await admin.reload()
  await clickAndWait(admin, admin.getByTestId('publication-toggle'), 'PUT')
  await admin.getByText('Not published').waitFor()
  check('the public project is gone', (await api('GET', `/public/projects/${projectId}`)).status === 404)
  check('and so is its image', (await api('GET', `/public/projects/${projectId}/image`)).status === 404)
  await audience.goto(`${EXPERIENCE}/projects/${projectId}`)
  await audience.getByTestId('not-published').waitFor()
  check('the experience app no longer shows it', true)
  check('no script errors in the authoring app', adminErrors.length === 0, adminErrors.join(' | '))
} finally {
  await browser.close()
}

console.log(failures === 0 ? '\ne2e passed' : `\ne2e FAILED: ${failures} check(s)`)
if (projectId) console.log(`test project: ${AUTHORING}/projects/${projectId}`)
process.exit(failures === 0 ? 0 : 1)
