// No WaveChat channels or identity requests: an ordinary offline Minecraft TCP client.
const fs = require('node:fs')
const mineflayer = require('/qa/node/node_modules/mineflayer')
const root = '/qa/gl-client/'
const seen = []
const customPackets = { '1.21': { play: { toClient: { types: { packet_declare_recipes: 'restBuffer' } } } } }
const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25565, version: '1.21', username: 'BridgeQA_Plain', auth: 'offline', customPackets })
let finished = false
function result(ok, reason) {
  if (finished) return
  finished = true
  fs.writeFileSync(root + 'plain-result.json', JSON.stringify({ ok, reason, wavechat_mod: false, messages: seen }))
  bot.end()
}
const timer = setTimeout(() => result(false, 'plain observer deadline'), 180000)
bot.on('error', () => result(false, 'plain observer connection error'))
bot.on('kicked', () => result(false, 'plain observer disconnected'))
bot.once('spawn', () => {
  bot.physicsEnabled = false
  fs.writeFileSync(root + 'plain-ready.signal', 'ordinary Minecraft client joined; no native channels registered\n')
})
bot.on('message', message => {
  const text = message.toString()
  if (/QA_NORMAL_|Reacciones \(m_|Mensaje eliminado \(m_/.test(text)) seen.push(text)
  if (text.includes('Mensaje eliminado (m_')) {
    const count = marker => seen.filter(value => value.includes(marker)).length
    const ok = count('QA_NORMAL_INITIAL') === 1 && count('QA_NORMAL_EDITED') === 1 && count('QA_NORMAL_REPLY') === 1 && count('Reacciones (m_') === 2
    result(ok, ok ? 'create/edit/reaction/reply/delete readable exactly once without the mod' : 'missing or duplicate readable lines')
    clearTimeout(timer)
  }
})
