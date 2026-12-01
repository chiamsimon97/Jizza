import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import type { JobReport } from '@/organization/jobTypes'
import { jobView } from '@/organization/model/jobFixtures'
import { ReportSection } from './ReportSection'

const report: JobReport = {
  fields: [
    { key: 'priority', label: 'Priority', type: 'text', required: true, value: 'P1', filledBy: 'Priya Nair' },
    { key: 'known_limits', label: 'Known limits', type: 'long_text', required: false, value: null, filledBy: null },
  ],
  filled: 1, total: 2, gates: [{ stage: 'QA sign-off', decision: 'approved', comment: 'Looks good', by: 'Meera', at: '2026-12-01T00:00:00Z' }],
  stages: [{ stage: 'PM', attempts: 2, seconds: 7200, doneBy: ['Priya Nair'] }], totalSeconds: 86400 * 3, reworkCount: 1, files: [],
  summary: { text: 'JOB-1 went through 1 stage.', draft: true },
}

describe('ReportSection', () => {
  it('shows nothing while a job has no report', () => {
    const { container } = render(<MemoryRouter><ReportSection view={jobView()} /></MemoryRouter>)
    expect(container).toBeEmptyDOMElement()
  })

  it('lists what came back, who filled it, time and rework', () => {
    render(<MemoryRouter><ReportSection view={jobView({ status: 'done', report })} /></MemoryRouter>)
    expect(screen.getByText(/1 of 2 fields filled · took 3 days · sent back 1 time/)).toBeInTheDocument()
    expect(screen.getByText('by Priya Nair')).toBeInTheDocument()
    expect(screen.getByText('Not filled')).toBeInTheDocument()
    expect(screen.getByText('ran 2 times')).toBeInTheDocument()
    expect(screen.getByText('2 hours')).toBeInTheDocument()
    expect(screen.getByText(/QA sign-off:/).closest('li')).toHaveTextContent('approved by Meera')
    expect(screen.getByText(/not saved/)).toBeInTheDocument()
  })

  it('leaves out the summary when there is none', () => {
    render(<MemoryRouter><ReportSection view={jobView({ status: 'done', report: { ...report, summary: null } })} /></MemoryRouter>)
    expect(screen.queryByText(/not saved/)).toBeNull()
  })
})
