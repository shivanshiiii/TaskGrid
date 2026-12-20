import {defineConfig} from '@playwright/test'
export default defineConfig({testDir:'./e2e',use:{baseURL:'http://localhost:3000',trace:'retain-on-failure'},timeout:60000})
