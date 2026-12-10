import { describe, expect, it } from 'vitest'
import { builderReducer, initialBuilder } from './state'
import { emptyPage } from '../types'

describe('builder history', () => {
  it('adds, moves, undoes and redoes', () => {
    let s = initialBuilder(emptyPage(), 'My page')
    s = builderReducer(s, { type: 'add', kind: 'table' })
    s = builderReducer(s, { type: 'add', kind: 'stat', index: 0 })
    expect(s.def.components.map(c => c.kind)).toEqual(['stat', 'table'])
    s = builderReducer(s, { type: 'undo' })
    expect(s.def.components.map(c => c.kind)).toEqual(['table'])
    s = builderReducer(s, { type: 'redo' })
    expect(s.def.components).toHaveLength(2)
  })

  it('folds a run of typing into one undo step', () => {
    let s = initialBuilder(emptyPage(), 'P')
    s = builderReducer(s, { type: 'title', title: 'Pa' })
    s = builderReducer(s, { type: 'title', title: 'Pag' })
    s = builderReducer(s, { type: 'title', title: 'Page' })
    s = builderReducer(s, { type: 'undo' })
    expect(s.title).toBe('P')
  })
})
