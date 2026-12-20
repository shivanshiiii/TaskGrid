import {test,expect} from '@playwright/test'
test('register, submit, execute and inspect a real prime task',async({page})=>{
 await page.goto('/');await page.getByRole('button',{name:'Create account'}).click()
 await page.getByLabel('Email address').fill('user-'+Date.now()+'@example.test')
 await page.getByLabel('Password').fill('LocalTestPass123')
 await page.getByRole('button',{name:'Create account'}).click()
 await expect(page.getByRole('heading',{name:'System overview'})).toBeVisible()
 await page.getByRole('link',{name:'New task'}).click()
 await page.getByLabel('Task name').fill('E2E prime calculation')
 await page.getByLabel('Upper limit').fill('20')
 await page.getByRole('button',{name:'Submit task'}).click()
 await expect(page.getByRole('heading',{name:'E2E prime calculation'})).toBeVisible()
 await expect(page.locator('pre').first()).toContainText('"primeCount": 8',{timeout:40000})
})
