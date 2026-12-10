import { describe, expect, it } from 'vitest'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { buildChart } from '@/organization/model/chart'
import { acmeTree, seat } from '@/organization/model/fixtures'
import type { OrgMember, OrgTree } from '@/organization/types'
import { Directory } from './Directory'

const show = (tree: OrgTree) => render(<Directory chart={buildChart(tree)} members={tree.members} />)

describe('Directory', () => {
  it('lists people with the email under the name, their role, team, level and load', () => {
    show(acmeTree())
    const rows = screen.getAllByRole('row')
    const ravi = rows.find(r => within(r).queryByText('Team Head'))!
    expect(within(ravi).getByText('Ravi Kumar')).toBeInTheDocument()
    expect(within(ravi).getByText('ravi@acme.test')).toBeInTheDocument()
    expect(within(ravi).getByText('Backend')).toBeInTheDocument()
    expect(within(ravi).getByText('L3 Lead')).toBeInTheDocument()
    expect(within(ravi).getAllByRole('cell')[4]).toHaveTextContent('2')
  })

  it('shows a member with no role in words', () => {
    show(acmeTree())
    const nikhil = screen.getAllByRole('row').find(r => within(r).queryByText('Nikhil Verma'))!
    expect(within(nikhil).getByText('No role yet')).toBeInTheDocument()
    expect(within(nikhil).getByText('nikhil@acme.test')).toBeInTheDocument()
  })

  it('shows empty roles with who they are for', () => {
    show(acmeTree())
    expect(screen.getByText('for Kavya, invitation sent')).toBeInTheDocument()
    expect(screen.getByText('Open role, nobody yet')).toBeInTheDocument()
  })

  it('narrows the list by a search and says when nothing matches', () => {
    show(acmeTree())
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'nikhil' } })
    expect(screen.getAllByRole('row')).toHaveLength(2)
    expect(screen.getByText('Showing 1–1 of 1')).toBeInTheDocument()
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'zzz' } })
    expect(screen.getByText('No person or role matches that search.')).toBeInTheDocument()
    expect(screen.getByText('Nothing to show')).toBeInTheDocument()
  })

  it('pages a big organization and goes back to the first page on a new search', () => {
    const tree = acmeTree()
    const members: OrgMember[] = Array.from({ length: 60 }, (_, i) => ({
      userId: `m${i}`, email: `person${String(i).padStart(2, '0')}@acme.test`, role: 'USER', displayName: `Person ${String(i).padStart(2, '0')}`, seats: 1,
    }))
    tree.members = members
    tree.seats = members.map((m, i) => seat(`s${i}`, 'u-back', `Role ${i}`, { holderUserId: m.userId, holderName: m.displayName, holderEmail: m.email, vacant: false }))
    show(tree)
    expect(screen.getByText('Showing 1–25 of 60')).toBeInTheDocument()
    expect(screen.getByText('Page 1 of 3')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Previous/ })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: /Next/ }))
    expect(screen.getByText('Showing 26–50 of 60')).toBeInTheDocument()
    expect(screen.getByText('Person 25')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Next/ }))
    expect(screen.getByText('Showing 51–60 of 60')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Next/ })).toBeDisabled()
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'person 37' } })
    expect(screen.getByText('Showing 1–1 of 1')).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Directory pages' })).not.toBeInTheDocument()
  })
})
