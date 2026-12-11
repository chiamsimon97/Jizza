import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import { Sources } from './Conversation'

describe('web source chips', () => {
  it('never puts a script link in an href', () => {
    render(<Sources sources={[
      { url: 'javascript:alert(1)', title: 'Bad page' },
      { url: 'https://example.com/good', title: 'Good page' },
    ]} />)
    expect(screen.getByText('Bad page').closest('a')?.getAttribute('href')).toBeNull()
    expect(screen.getByText('Good page').closest('a')?.getAttribute('href')).toBe('https://example.com/good')
  })
})
