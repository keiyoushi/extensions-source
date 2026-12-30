const factories = {}, modules = {}

globalThis.TURBOPACK = {
  push([, ...items]) {
    let ids = []
    for (const item of items) {
      if (typeof item === 'function') {
        for (const id of ids) factories[id] = item
        ids = []
      } else ids.push(item)
    }
  },
}

Object.hasOwn = (object, name) => Object.prototype.hasOwnProperty.call(object, name)

globalThis.atob = text => {
  const letters = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/'
  let bits = 0, size = 0, bytes = ''
  for (const letter of text.replace(/=+$/, '')) {
    const value = letters.indexOf(letter)
    if (value < 0) throw Error('Not base64')
    bits = bits << 6 | value
    size += 6
    if (size >= 8) bytes += String.fromCharCode(bits >> (size -= 8) & 255)
  }
  return bytes
}

// Only React comes from another script: its hooks run what they are given
const hooks = { names: new Proxy({}, { get: () => effect => effect() }) }

function load(id) {
  if (id in modules) return modules[id]
  if (!(id in factories)) return hooks
  const module = modules[id] = { exports: {} }
  const context = {
    g: globalThis,
    e: module.exports,
    i: id => {
      const { names, exports } = load(id)
      return names || { default: exports }
    },
    r: id => load(id).exports,
    s: (list, target = id) => {
      if (!(target in modules)) modules[target] = { exports: {} }
      const names = modules[target].names = {}
      for (let i = 0; i < list.length;) {
        const name = list[i++], value = list[i++]
        if (value === 0) names[name] = list[i++]
        else Object.defineProperty(names, name, { get: value })
      }
    },
  }
  factories[id](context, module, module.exports)
  return module
}

const find = name => Object.values(modules).find(it => it.names && it.names[name]).names

function read(id, elements) {
  for (const props of elements) load(id).names.default(props)
  const keys = find('K'), constants = find('J')
  const axis = keys.K(constants.e), pitch = keys.K(constants.Z)
  if (!axis || !pitch) throw Error('No keys')
  return JSON.stringify({
    axis,
    pitch,
    salt: constants.J,
    secret: constants.o,
    tokenStep: constants.c,
    keyStep: constants.s,
    keyOffset: constants.R,
    fields: constants.v,
  })
}

const rename = (name, text) => JSON.stringify(find('J')[name](JSON.parse(text)))
