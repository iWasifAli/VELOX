import { expect, test } from '@playwright/test'

test('six cockpit themes preserve the dock and respect motion and driver preferences', async ({ page }) => {
  test.setTimeout(120_000)
  await page.goto('./#themes')
  const chooser = page.getByRole('group', { name: 'Cockpit theme' })
  const display = page.locator('.display')
  const reduce = page.getByRole('checkbox', { name: 'Reduce motion' })
  await expect(reduce).toBeChecked()
  await expect(reduce).toBeDisabled()
  expect(await reduce.evaluate((item) => item.clientWidth)).toBeLessThanOrEqual(24)
  const dock = display.locator('.dock svg')
  await expect(dock).toHaveCount(8)
  for (const width of [320, 1024]) {
    await page.setViewportSize({ width, height: 600 })
    for (const right of [false, true]) {
      const driver = page.getByRole('button', { name: 'Right-hand drive' })
      if ((await driver.getAttribute('aria-pressed')) !== String(right)) await driver.click()
      const positions = () => dock.evaluateAll((icons) => icons.map((item) => item.getBoundingClientRect().left))
      const start = await positions()
      expect(start[0] > start[7]).toBe(right)
      for (const name of ['Modern', 'Clean', 'Futuristic', 'Elegant', 'Simple', 'Sport']) {
        const button = chooser.getByRole('button', { name })
        await button.click()
        await expect(display).toHaveAttribute('data-theme', name)
        await expect(button).toHaveAttribute('aria-pressed', 'true')
        for (const label of ['Preview by day', 'Preview at night']) {
          await page.getByRole('button', { name: label }).click()
          expect(await positions()).toEqual(start)
        }
      }
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
  }
  await page.emulateMedia({ reducedMotion: 'no-preference' })
  await page.reload()
  await expect(reduce).toBeEnabled()
  await reduce.check()
  await expect(display).toHaveAttribute('data-still', 'true')
})
