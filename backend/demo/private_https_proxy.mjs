import http from 'node:http'
import https from 'node:https'
import { readFile, stat } from 'node:fs/promises'
import { extname, normalize, resolve, sep } from 'node:path'

const MAX_API_BODY_BYTES = 64 * 1024

export const SPA_CONTENT_SECURITY_POLICY =
  "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; " +
  "font-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'self'; " +
  "frame-ancestors 'none'; object-src 'none'"

export const PERMISSIONS_POLICY =
  'camera=(), microphone=(), geolocation=(), payment=(), usb=()'

const STRIPPED_HEADERS = new Set([
  'x-forwarded-for',
  'x-forwarded-proto',
  'x-forwarded-host',
  'x-forwarded-port',
  'x-forwarded-prefix',
  'forwarded',
  'x-real-ip',
  'x-proxy-secret',
  'via',
])

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
  '.woff2': 'font/woff2',
}

function normalizeRemoteAddress(address) {
  if (!address) return '127.0.0.1'
  if (address === '::1' || address === '::ffff:127.0.0.1') return '127.0.0.1'
  if (address.startsWith('::ffff:')) return address.slice(7)
  return address
}

function parseValidatedHost(rawHost, allowedHosts) {
  if (!rawHost || typeof rawHost !== 'string' || rawHost.length > 260) return null
  const trimmed = rawHost.trim().toLowerCase()
  if (/[\s,@/\\]/.test(trimmed)) return null
  const colonIndex = trimmed.indexOf(':')
  let host = trimmed
  if (colonIndex >= 0) {
    if (trimmed.indexOf(':', colonIndex + 1) >= 0) return null
    host = trimmed.slice(0, colonIndex)
    const portPart = trimmed.slice(colonIndex + 1)
    if (!/^\d{1,5}$/.test(portPart)) return null
    const portNum = Number(portPart)
    if (portNum < 1 || portNum > 65535) return null
  }
  return allowedHosts.has(host) ? host : null
}

function writeJsonError(res, status, message) {
  const payload = JSON.stringify({ status, message, error: message })
  res.writeHead(status, {
    'Content-Type': 'application/json',
    'Cache-Control': 'no-store',
    'Content-Length': Buffer.byteLength(payload),
    'Strict-Transport-Security': 'max-age=31536000; includeSubDomains',
    'X-Content-Type-Options': 'nosniff',
    'X-Frame-Options': 'DENY',
    'Referrer-Policy': 'no-referrer',
    'Permissions-Policy': PERMISSIONS_POLICY,
    'Content-Security-Policy': "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
  })
  res.end(payload)
}

/**
 * Starts a local-only HTTPS reverse proxy on 127.0.0.1 serving the built React SPA
 * and reverse-proxying /api to the loopback Spring backend under one HTTPS origin.
 */
export async function startPrivateHttpsProxy({
  cert,
  key,
  backendPort,
  distDir,
  proxySecret,
  allowedHosts = ['localhost', '127.0.0.1'],
  port = 0,
}) {
  if (!Number.isInteger(backendPort) || backendPort < 1024 || backendPort > 65535 || backendPort === 8080) {
    throw new Error('backendPort must be a dedicated loopback port between 1024 and 65535 (not 8080).')
  }
  if (!proxySecret || proxySecret.length < 16) {
    throw new Error('proxySecret must be at least 16 characters.')
  }
  const distRoot = resolve(distDir)
  const indexPath = resolve(distRoot, 'index.html')
  await stat(indexPath)

  const allowedSet = new Set(allowedHosts.map((h) => h.toLowerCase()))
  let listenPort = 0

  const server = https.createServer(
    {
      cert,
      key,
      minVersion: 'TLSv1.2',
      honorCipherOrder: true,
    },
    async (req, res) => {
      try {
        const validatedHost = parseValidatedHost(req.headers.host, allowedSet)
        if (!validatedHost) {
          writeJsonError(res, 400, 'Invalid host header')
          return
        }

        const requestUrl = new URL(req.url || '/', `https://${validatedHost}:${listenPort}`)
        const pathname = requestUrl.pathname

        if (pathname === '/api' || pathname.startsWith('/api/')) {
          proxyApiRequest(req, res, {
            backendPort,
            validatedHost,
            listenPort,
            proxySecret,
          })
          return
        }

        if (pathname === '/actuator' || pathname.startsWith('/actuator/')) {
          writeJsonError(res, 404, 'Not found')
          return
        }

        if (req.method !== 'GET' && req.method !== 'HEAD') {
          writeJsonError(res, 405, 'Method not allowed')
          return
        }

        await serveStaticAsset(req, res, distRoot, indexPath, pathname)
      } catch {
        if (!res.headersSent) {
          writeJsonError(res, 502, 'Bad gateway')
        } else {
          res.destroy()
        }
      }
    },
  )

  await new Promise((resolveListen, rejectListen) => {
    server.once('error', rejectListen)
    server.listen(port, '127.0.0.1', () => {
      server.off('error', rejectListen)
      listenPort = server.address().port
      resolveListen()
    })
  })

  return {
    port: listenPort,
    origin: `https://localhost:${listenPort}`,
    close: () => new Promise((resolveClose, rejectClose) => {
      server.close((err) => (err ? rejectClose(err) : resolveClose()))
    }),
  }
}

function proxyApiRequest(req, res, { backendPort, validatedHost, listenPort, proxySecret }) {
  const contentLength = Number(req.headers['content-length'])
  if (Number.isFinite(contentLength) && contentLength > MAX_API_BODY_BYTES) {
    req.resume()
    writeJsonError(res, 413, 'Request payload too large')
    return
  }

  const upstreamHeaders = {}
  for (const [name, value] of Object.entries(req.headers)) {
    const lower = name.toLowerCase()
    if (STRIPPED_HEADERS.has(lower) || lower === 'connection' || lower === 'keep-alive') {
      continue
    }
    upstreamHeaders[lower] = value
  }

  // Overwrite with verified proxy metadata; never forward client-controlled forwarding headers.
  upstreamHeaders.host = `${validatedHost}:${listenPort}`
  upstreamHeaders['x-forwarded-for'] = normalizeRemoteAddress(req.socket.remoteAddress)
  upstreamHeaders['x-forwarded-proto'] = 'https'
  upstreamHeaders['x-forwarded-host'] = `${validatedHost}:${listenPort}`
  upstreamHeaders['x-forwarded-port'] = String(listenPort)
  upstreamHeaders['x-proxy-secret'] = proxySecret

  const upstream = http.request(
    {
      hostname: '127.0.0.1',
      port: backendPort,
      method: req.method,
      path: req.url,
      headers: upstreamHeaders,
      timeout: 15_000,
    },
    (upstreamRes) => {
      const responseHeaders = { ...upstreamRes.headers }
      // Preserve Set-Cookie, Retry-After, and security headers exactly as issued by Spring.
      res.writeHead(upstreamRes.statusCode || 502, responseHeaders)
      upstreamRes.pipe(res)
    },
  )

  let receivedBytes = 0
  let abortedForSize = false
  req.on('data', (chunk) => {
    receivedBytes += chunk.length
    if (receivedBytes > MAX_API_BODY_BYTES && !abortedForSize) {
      abortedForSize = true
      upstream.destroy()
      if (!res.headersSent) {
        writeJsonError(res, 413, 'Request payload too large')
      }
      req.destroy()
    }
  })

  upstream.on('timeout', () => {
    upstream.destroy(new Error('Upstream timeout'))
  })
  upstream.on('error', () => {
    if (abortedForSize) return
    if (!res.headersSent) {
      writeJsonError(res, 502, 'Upstream unavailable')
    } else {
      res.destroy()
    }
  })

  req.pipe(upstream)
}

async function serveStaticAsset(req, res, distRoot, indexPath, pathname) {
  let targetPath = indexPath
  if (pathname !== '/' && pathname !== '') {
    let decoded
    try {
      decoded = decodeURIComponent(pathname)
    } catch {
      writeJsonError(res, 400, 'Invalid path')
      return
    }
    if (decoded.includes('\0')) {
      writeJsonError(res, 400, 'Invalid path')
      return
    }
    const candidate = resolve(distRoot, '.' + normalize(decoded))
    if (candidate !== distRoot && !candidate.startsWith(distRoot + sep)) {
      writeJsonError(res, 403, 'Forbidden')
      return
    }
    try {
      const info = await stat(candidate)
      if (info.isFile()) {
        targetPath = candidate
      }
    } catch {
      // SPA navigation fallback to index.html for non-file routes without an extension.
      if (extname(decoded)) {
        writeJsonError(res, 404, 'Not found')
        return
      }
    }
  }

  const content = await readFile(targetPath)
  const mime = MIME_TYPES[extname(targetPath).toLowerCase()] || 'application/octet-stream'
  res.writeHead(200, {
    'Content-Type': mime,
    'Content-Length': content.length,
    'Cache-Control': targetPath === indexPath ? 'no-cache' : 'public, max-age=300',
    'Strict-Transport-Security': 'max-age=31536000; includeSubDomains',
    'X-Content-Type-Options': 'nosniff',
    'X-Frame-Options': 'DENY',
    'Referrer-Policy': 'no-referrer',
    'Permissions-Policy': PERMISSIONS_POLICY,
    'Content-Security-Policy': SPA_CONTENT_SECURITY_POLICY,
  })
  if (req.method === 'HEAD') {
    res.end()
  } else {
    res.end(content)
  }
}
