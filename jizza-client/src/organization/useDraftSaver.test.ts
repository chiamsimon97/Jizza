import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { act, renderHook } from '@testing-library/react'
import { useDraftSaver } from './useDraftSaver'

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

const base = { n: 0 }

describe('useDraftSaver', () => {
  it('waits for a pause, then saves the latest copy once', async () => {
    const save = vi.fn().mockResolvedValue(undefined)
    const { result, rerender } = renderHook(({ value }) => useDraftSaver({ value, initial: base, save, delay: 500 }), { initialProps: { value: base } })
    expect(result.current.state).toBe('saved')
    rerender({ value: { n: 1 } })
    rerender({ value: { n: 2 } })
    expect(result.current.state).toBe('dirty')
    await act(async () => { await vi.advanceTimersByTimeAsync(499) })
    expect(save).not.toHaveBeenCalled()
    await act(async () => { await vi.advanceTimersByTimeAsync(2) })
    expect(save).toHaveBeenCalledTimes(1)
    expect(save).toHaveBeenCalledWith({ n: 2 })
    expect(result.current.state).toBe('saved')
  })

  it('does not save what the server already holds, and saves nothing while it is not enabled', async () => {
    const save = vi.fn().mockResolvedValue(undefined)
    const { rerender } = renderHook(({ value, enabled }) => useDraftSaver({ value, initial: base, save, enabled, delay: 10 }), { initialProps: { value: base, enabled: true } })
    await act(async () => { await vi.advanceTimersByTimeAsync(50) })
    rerender({ value: { n: 1 }, enabled: false })
    await act(async () => { await vi.advanceTimersByTimeAsync(50) })
    expect(save).not.toHaveBeenCalled()
  })

  it('sends one request at a time and saves again what changed while one was out', async () => {
    let release: () => void = () => {}
    const save = vi.fn().mockImplementationOnce(() => new Promise<void>(r => { release = r })).mockResolvedValue(undefined)
    const { result, rerender } = renderHook(({ value }) => useDraftSaver({ value, initial: base, save, delay: 10 }), { initialProps: { value: base } })
    rerender({ value: { n: 1 } })
    await act(async () => { await vi.advanceTimersByTimeAsync(20) })
    expect(save).toHaveBeenCalledTimes(1)
    expect(result.current.state).toBe('saving')
    rerender({ value: { n: 2 } })
    await act(async () => { await vi.advanceTimersByTimeAsync(20) })
    expect(save).toHaveBeenCalledTimes(1)
    await act(async () => { release(); await vi.advanceTimersByTimeAsync(0) })
    expect(save).toHaveBeenCalledTimes(2)
    expect(save).toHaveBeenLastCalledWith({ n: 2 })
    expect(result.current.state).toBe('saved')
  })

  it('flush saves at once and says whether it worked; a failure keeps the reason and the unsaved copy', async () => {
    const save = vi.fn().mockRejectedValueOnce(new Error('Too large')).mockResolvedValue(undefined)
    const { result, rerender } = renderHook(({ value }) => useDraftSaver({ value, initial: base, save, delay: 10_000 }), { initialProps: { value: base } })
    rerender({ value: { n: 1 } })
    let ok = true
    await act(async () => { ok = await result.current.flush() })
    expect(ok).toBe(false)
    expect(result.current.state).toBe('error')
    expect((result.current.error as Error).message).toBe('Too large')
    await act(async () => { ok = await result.current.flush() })
    expect(ok).toBe(true)
    expect(result.current.state).toBe('saved')
    expect(result.current.error).toBeNull()
  })

  it('sends a copy that is still unsaved when the screen goes', async () => {
    const save = vi.fn().mockResolvedValue(undefined)
    const { rerender, unmount } = renderHook(({ value }) => useDraftSaver({ value, initial: base, save, delay: 10_000 }), { initialProps: { value: base } })
    rerender({ value: { n: 7 } })
    unmount()
    await act(async () => { await vi.advanceTimersByTimeAsync(0) })
    expect(save).toHaveBeenCalledWith({ n: 7 })
  })
})
