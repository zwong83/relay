import { useState, type DragEvent } from 'react'
import {
  AlignLeft,
  AlignCenter,
  AlignRight,
  ArrowDown,
  ArrowUp,
  BadgeCheck,
  Calendar,
  Copy,
  Heading,
  Image,
  LayoutList,
  List,
  Minus,
  Move,
  MoveVertical,
  PanelBottom,
  Plus,
  Text,
  TextCursorInput,
  Trash2,
  Undo2,
  ChartNoAxesColumn,
} from 'lucide-react'
import { Content, grid, type Layout, type Block, type Row } from './notifications'

const components = [
  ['heading', 'Heading', Heading, { text: 'Update' }],
  ['text', 'Text', Text, { text: 'Write your message' }],
  ['field', 'Field', TextCursorInput, { label: 'Label', text: 'Value' }],
  [
    'fields',
    'Field group',
    LayoutList,
    {
      items: [
        { label: 'Project', value: 'Relay' },
        { label: 'Status', value: 'In progress' },
      ],
    },
  ],
  ['badge', 'Badge', BadgeCheck, { text: 'New', variant: 'info' }],
  ['date', 'Date & time', Calendar, { text: '{{date}}' }],
  ['progress', 'Progress', ChartNoAxesColumn, { value: 65 }],
  ['list', 'List', List, { items: ['First item', 'Second item'] }],
  ['image', 'Image', Image, { src: '', text: 'Image description' }],
  ['divider', 'Divider', Minus, {}],
  ['spacer', 'Spacer', MoveVertical, { padding: 8 }],
  ['footer', 'Footer', PanelBottom, { text: 'Sent by Relay' }],
] as const
const presets = [[12], [6, 6], [4, 8], [8, 4], [4, 4, 4]]
type Position = [number, number]
type Source = Position | Block['type']
export const single = (component?: Block): Row => ({ gap: 8, columns: [{ span: 12, component }] })

export function Picture({ title, change }: { title: string; change: (src: string) => void }) {
  const [error, setError] = useState('')
  return (
    <>
      <label>
        {title}
        <input
          type="file"
          accept="image/png,image/jpeg"
          onChange={(e) => {
            const file = e.target.files?.[0]
            if (!file) return
            setError('')
            try {
              if (file.size > 46000) throw Error('Use a PNG or JPEG under 46 KB.')
              const reader = new FileReader()
              reader.onload = () => change(String(reader.result))
              reader.onerror = () => setError('Unable to load image.')
              reader.readAsDataURL(file)
            } catch (e) {
              setError((e as Error).message)
            }
          }}
        />
      </label>
      {error && <small role="alert">{error}</small>}
    </>
  )
}

function Slider({
  title,
  value,
  change,
  min = 0,
  max = 24,
}: {
  title: string
  value: number
  change: (v: number) => void
  min?: number
  max?: number
}) {
  return (
    <label className="nt-slider">
      {title}{' '}
      <output>
        {value}
        {max === 100 ? '%' : ' px'}
      </output>
      <input
        type="range"
        aria-label={title}
        value={value}
        min={min}
        max={max}
        onChange={(e) => change(+e.target.value)}
      />
    </label>
  )
}

function Properties({ b, change }: { b: Block; change: (patch: Partial<Block>) => void }) {
  return (
    <>
      {b.type === 'image' && <Picture title="Image file" change={(src) => change({ src })} />}
      {b.label !== undefined && (
        <label>
          Label
          <input value={b.label} onChange={(e) => change({ label: e.target.value })} />
        </label>
      )}
      {b.text !== undefined && (
        <label>
          {b.type === 'image' ? 'Alt text' : 'Content'}
          <textarea rows={2} value={b.text} onChange={(e) => change({ text: e.target.value })} />
        </label>
      )}
      {b.items?.map((item, i) => {
        const update = (v: typeof item) =>
          change({ items: b.items!.map((old, j) => (i === j ? v : old)) })
        return (
          <div key={i} className="nt-item">
            {typeof item === 'string' ? (
              <label>
                Item {i + 1}
                <input value={item} onChange={(e) => update(e.target.value)} />
              </label>
            ) : (
              <>
                <label>
                  Label
                  <input
                    value={item.label}
                    onChange={(e) => update({ ...item, label: e.target.value })}
                  />
                </label>
                <label>
                  Value
                  <input
                    value={item.value}
                    onChange={(e) => update({ ...item, value: e.target.value })}
                  />
                </label>
              </>
            )}
            <button
              aria-label={'Remove item ' + (i + 1)}
              disabled={b.items!.length < 2}
              onClick={() => change({ items: b.items!.filter((_, j) => j !== i) })}
            >
              <Minus />
            </button>
          </div>
        )
      })}
      {b.items && (
        <button
          disabled={b.items.length >= 12}
          onClick={() =>
            change({
              items: [
                ...b.items!,
                b.type === 'list' ? 'New item' : { label: 'Label', value: 'Value' },
              ],
            })
          }
        >
          <Plus />
          Add item
        </button>
      )}
      {b.type === 'badge' && (
        <label>
          Badge color
          <select value={b.variant} onChange={(e) => change({ variant: e.target.value })}>
            {['info', 'success', 'warning', 'danger'].map((v) => (
              <option key={v}>{v}</option>
            ))}
          </select>
        </label>
      )}
      {b.type === 'progress' && (
        <label>
          Percent or variable
          <input
            value={b.value}
            onChange={(e) =>
              change({
                value: /^\d+$/.test(e.target.value) ? Number(e.target.value) : e.target.value,
              })
            }
          />
        </label>
      )}
      <div className="nt-line">
        <small>Alignment</small>
        {(['left', 'center', 'right'] as const).map((v, i) => {
          const Icon = [AlignLeft, AlignCenter, AlignRight][i]
          return (
            <button
              key={v}
              title={'Align ' + v}
              aria-pressed={(b.align || 'left') === v}
              onClick={() => change({ align: v })}
            >
              <Icon />
            </button>
          )
        })}
      </div>
      <Slider
        title="Width"
        min={30}
        max={100}
        value={b.width ?? 100}
        change={(width) => change({ width })}
      />
      <Slider
        title="Vertical padding"
        value={b.padding ?? 4}
        change={(padding) => change({ padding })}
      />
    </>
  )
}

export function Builder({ layout, change }: { layout: Layout; change: (v: Layout) => void }) {
  const [selection, select] = useState<Position>([0, 0])
  const [undo, setUndo] = useState<Layout[]>([])
  const [drag, setDrag] = useState<Source>()
  const [moving, move] = useState(false)
  const [target, highlight] = useState('')
  const [i, j] = selection
  const row = layout.rows[i]
  const block = row?.columns[j]?.component
  const copy = () => structuredClone(layout)
  function commit(next: Layout, pos = selection) {
    setUndo((list) => [...list.slice(-39), layout])
    change(next)
    select(pos)
    move(false)
  }
  function updateRow(apply: (r: Row) => void) {
    const next = copy()
    apply(next.rows[i])
    commit(next)
  }
  function resize(spans: number[]) {
    const next = copy()
    const cells = next.rows[i].columns
    next.rows[i].columns = spans.map((span, k) => ({ span, component: cells[k]?.component }))
    const overflow = cells
      .slice(spans.length)
      .flatMap((c) => (c.component ? [single(c.component)] : []))
    next.rows.splice(i + 1, 0, ...overflow)
    commit(next, [i, Math.min(j, spans.length - 1)])
  }
  function insert(source: Source, r: number, c?: number) {
    const next = copy()
    const origin = typeof source === 'string' ? undefined : next.rows[source[0]].columns[source[1]]
    const b =
      typeof source === 'string'
        ? ({
            type: source,
            ...structuredClone(components.find((x) => x[0] === source)![3]),
          } as Block)
        : origin?.component
    if (!b) return
    if (c !== undefined) {
      const dest = next.rows[r].columns[c]
      if (origin) origin.component = dest.component
      else if (dest.component) next.rows.splice(r + 1, 0, single(dest.component))
      dest.component = b
      commit(next, [r, c])
    } else {
      if (origin && typeof source !== 'string') {
        origin.component = undefined
        if (next.rows[source[0]].columns.every((col) => !col.component)) {
          next.rows.splice(source[0], 1)
          if (source[0] < r) r--
        }
      }
      next.rows.splice(r, 0, single(b))
      commit(next, [r, 0])
    }
  }
  function draggable(source: Source) {
    return {
      draggable: true,
      onDragStart: (e: DragEvent) => {
        e.dataTransfer.setData('text/plain', 'Relay component')
        e.dataTransfer.effectAllowed = 'copyMove'
        setDrag(source)
      },
      onDragEnd: () => {
        setDrag(undefined)
        highlight('')
      },
    }
  }
  function drop(r: number, c?: number) {
    const id = r + '-' + c
    return {
      'data-drop': target === id || undefined,
      onDragOver: (e: DragEvent) => {
        if (drag === undefined) return
        e.preventDefault()
        e.dataTransfer.dropEffect = typeof drag === 'string' ? 'copy' : 'move'
        highlight(id)
      },
      onDrop: (e: DragEvent) => {
        e.preventDefault()
        if (drag !== undefined) insert(drag, r, c)
        setDrag(undefined)
        highlight('')
      },
    }
  }
  function gap(r: number) {
    return (
      <button
        className="nt-insert"
        aria-label={'Insert row ' + (r + 1)}
        {...drop(r)}
        onClick={() => {
          if (moving) return insert(selection, r)
          const next = copy()
          next.rows.splice(r, 0, single())
          commit(next, [r, 0])
        }}
      >
        <Plus />
      </button>
    )
  }
  function shift(by: number) {
    const next = copy()
    next.rows.splice(i + by, 0, next.rows.splice(i, 1)[0])
    commit(next, [i + by, j])
  }
  function remove() {
    const next = copy()
    if (!block && row.columns.some((c) => c.component)) {
      const remaining = row.columns.filter((c) => c.component)
      next.rows[i].columns = remaining.map((c) => ({ ...c, span: 12 / remaining.length }))
      commit(next, [i, 0])
      return
    }
    next.rows[i].columns[j].component = undefined
    if (!next.rows[i].columns.some((col) => col.component)) next.rows.splice(i, 1)
    commit(next, [Math.max(0, Math.min(i, next.rows.length - 1)), 0])
  }
  return (
    <div className="nt-work">
      <div className="nt-canvas">
        <div className="nt-line">
          <strong>Message layout</strong>
          <button
            disabled={!undo.length}
            onClick={() => {
              change(undo.at(-1)!)
              setUndo(undo.slice(0, -1))
              select([0, 0])
              move(false)
            }}
          >
            <Undo2 /> Undo
          </button>
        </div>
        <p>
          {moving
            ? 'Select a destination to move or swap.'
            : 'Drag a component here or select one to add it. Use {{name}} for dynamic text.'}
        </p>
        <div
          className="nt-sheet"
          style={{ '--row-gap': layout.rowGap + 'px' } as React.CSSProperties}
        >
          {layout.rows.map((r, k) => (
            <div key={k}>
              {gap(k)}
              <div className="nt-row" style={grid(r)}>
                {r.columns.map(({ component: b }, l) => (
                  <button
                    key={l}
                    className="nt-cell"
                    aria-label={
                      'Row ' + (k + 1) + ' column ' + (l + 1) + ' ' + (b?.type || 'empty')
                    }
                    aria-pressed={k === i && j === l}
                    {...(b ? draggable([k, l]) : {})}
                    {...drop(k, l)}
                    onClick={() => (moving ? insert(selection, k, l) : select([k, l]))}
                  >
                    {b ? <Content block={b} /> : <small>Drop here</small>}
                  </button>
                ))}
              </div>
            </div>
          ))}
          {gap(layout.rows.length)}
          {!layout.rows.length && (
            <button
              className="nt-cell"
              {...drop(0)}
              onClick={() => commit({ ...layout, rows: [single()] })}
            >
              Start a row
            </button>
          )}
        </div>
      </div>
      <div className="nt-inspector">
        <strong>Components</strong>
        <div className="nt-palette">
          {components.map(([type, name, Icon]) => (
            <button
              key={type}
              {...draggable(type)}
              onClick={() =>
                insert(type, row ? (block ? i + 1 : i) : 0, row && !block ? j : undefined)
              }
            >
              <Icon />
              {name}
            </button>
          ))}
        </div>
        {row && (
          <>
            <div className="nt-line">
              <strong>Row {i + 1}</strong>
              <button title="Move row up" disabled={i === 0} onClick={() => shift(-1)}>
                <ArrowUp />
              </button>
              <button
                title="Move row down"
                disabled={i === layout.rows.length - 1}
                onClick={() => shift(1)}
              >
                <ArrowDown />
              </button>
              <button
                title="Duplicate row"
                onClick={() => {
                  const next = copy()
                  next.rows.splice(i + 1, 0, structuredClone(row))
                  commit(next, [i + 1, j])
                }}
              >
                <Copy />
              </button>
              <button
                title={
                  block
                    ? 'Remove component'
                    : row.columns.some((c) => c.component)
                      ? 'Remove empty columns'
                      : 'Remove empty row'
                }
                onClick={remove}
              >
                <Trash2 />
              </button>
            </div>
            <div className="nt-line">
              <small>Columns</small>
              {presets.map((spans) => (
                <button
                  key={spans.join()}
                  className="nt-preset"
                  title={'Columns ' + spans.join('/')}
                  aria-pressed={row.columns.map((c) => c.span).join() === spans.join()}
                  onClick={() => resize(spans)}
                >
                  {spans.map((v, k) => (
                    <span style={{ flex: v }} key={k} />
                  ))}
                </button>
              ))}
            </div>
            {block && (
              <>
                <div className="nt-line">
                  <strong>{components.find((c) => c[0] === block.type)?.[1]}</strong>
                  <button aria-pressed={moving} onClick={() => move(!moving)}>
                    <Move />
                    {moving ? 'Cancel' : 'Move'}
                  </button>
                </div>
                <Properties
                  b={block}
                  change={(patch) =>
                    updateRow((r) => {
                      r.columns[j].component = { ...block, ...patch }
                    })
                  }
                />
              </>
            )}
            {row.columns.length > 1 && (
              <Slider
                title="Column gap"
                value={row.gap}
                change={(gap) =>
                  updateRow((r) => {
                    r.gap = gap
                  })
                }
              />
            )}
          </>
        )}
        <Slider
          title="Row gap"
          value={layout.rowGap}
          change={(rowGap) => commit({ ...layout, rowGap })}
        />
      </div>
    </div>
  )
}
