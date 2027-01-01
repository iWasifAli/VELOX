import { z } from 'zod'
import { readBoundedJson } from './boundedJson'
import { api } from './config'

const INVITATION_MAX_BYTES = 16 * 1024

export type Invitation = { purpose: 'join' | 'pair'; token: string }
export function parseInvite(value: string, origin: string): Invitation | null {
  const prefix = origin + import.meta.env.BASE_URL + 'scan'
  if (!value.startsWith(prefix)) return null
  const result = /^\/?#(join|pair)=([a-zA-Z0-9_-]{22,128})$/.exec(value.slice(prefix.length))
  if (!result) return null
  return { purpose: result[1] as Invitation['purpose'], token: result[2] }
}

const details = z.object({
  panelName: z.string().trim().min(1).max(128),
  expiresAt: z.iso.datetime({ offset: true }),
})
type Details = z.infer<typeof details>
export const expired = 'This code has expired or has already been used. Request a new code on the panel.'

export async function connect(
  invite: Invitation,
  access: string | undefined,
  approve: boolean,
  signal: AbortSignal,
): Promise<Details | { requestId: string } | null> {
  const driver = invite.purpose === 'pair'
  if (!api || (driver && !access))
    throw new Error('Connection unavailable. Please sign in or try again later.')
  const resource = driver ? '/v1/auth/pairing/' : '/v1/passenger/invitations/'
  const suffix = approve ? (driver ? '/approve' : '/join') : ''
  const request = await fetch(api + resource + invite.token + suffix, {
    method: approve ? 'POST' : 'GET',
    signal,
    redirect: 'error',
    cache: 'no-store',
    credentials: driver ? 'omit' : 'include',
    headers: driver ? { Authorization: 'Bearer ' + access } : {},
  })
  if ([404, 409, 410].includes(request.status)) throw new Error(expired)
  if (request.status === 401 || request.status === 403)
    throw new Error('Request declined. Check your sign-in and get a fresh code.')
  if (!approve && request.status === 200) {
    const data = details.safeParse(await readBoundedJson(request, INVITATION_MAX_BYTES))
    if (data.success) {
      if (Date.parse(data.data.expiresAt) <= Date.now()) throw new Error(expired)
      return data.data
    }
  }
  if (approve && driver && request.status === 204) return null
  if (approve && !driver && request.status === 202) {
    const receipt = z.object({ requestId: z.uuid() }).safeParse(await readBoundedJson(request, INVITATION_MAX_BYTES))
    if (receipt.success) return receipt.data
  }
  throw new Error('The service could not confirm this request. Check the panel before trying again.')
}
