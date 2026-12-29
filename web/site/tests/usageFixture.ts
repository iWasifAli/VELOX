export const limits = {
  asOf: '2028-03-05T09:02:11.457182Z',
  services: {
    traffic: {
      status: 'available', unit: 'requests', period: 'daily', used: 3, limit: 12, remaining: 9,
      resetAt: '2028-03-06T00:00:00Z', overrideExpiresAt: '2028-03-05T18:10:30.500000Z',
    },
    weather: {
      status: 'paused', unit: 'requests', period: 'monthly', used: 11, limit: 40, remaining: 29,
      resetAt: '2028-04-01T00:00:00Z', overrideExpiresAt: null,
    },
    passenger: {
      status: 'exhausted', unit: 'sessions', period: 'daily', used: 7, limit: 5, remaining: 0,
      resetAt: '2028-03-06T00:00:00Z', overrideExpiresAt: null,
    },
    storage: {
      status: 'available', unit: 'MiB', period: 'storage', used: 1.25, limit: 5, remaining: 3.75,
      resetAt: null, overrideExpiresAt: null,
    },
  },
}
