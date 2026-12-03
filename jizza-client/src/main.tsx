import React from 'react'
import ReactDOM from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import { QueryClientProvider } from '@tanstack/react-query'
import App from './App'
import './index.css'
import './store/themeStore'
import { queryClient } from './lib/queryClient'
import { ErrorBoundary } from './components/ui/ErrorBoundary'
import { ConfirmHost } from './components/ui/confirm'

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <QueryClientProvider client={queryClient}>
      <BrowserRouter>
        <ErrorBoundary fullPage>
          <App />
          <ConfirmHost />
        </ErrorBoundary>
      </BrowserRouter>
    </QueryClientProvider>
  </React.StrictMode>,
)
