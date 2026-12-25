import { spawnSync } from 'node:child_process'
import { copyFileSync, existsSync } from 'node:fs'
import path from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT_DIR = path.resolve(__dirname, '..')
const BACKEND_DIR = path.join(ROOT_DIR, 'backend')
const FRONTEND_DIR = path.join(ROOT_DIR, 'frontend')
const AGENT_DIR = path.join(ROOT_DIR, 'agent-service')
const IS_WIN = process.platform === 'win32'

function run(command, args, cwd = ROOT_DIR) {
  const result = spawnSync(command, args, {
    cwd,
    stdio: 'inherit',
    shell: IS_WIN,
  })
  if (result.error) {
    console.error(`[trustmesh] Failed to run "${command}": ${result.error.message}`)
    process.exit(1)
  }
  if (typeof result.status === 'number' && result.status !== 0) {
    process.exit(result.status)
  }
}

function mvnwCommand() {
  return IS_WIN ? 'mvnw.cmd' : './mvnw'
}

function npmCommand() {
  return IS_WIN ? 'npm.cmd' : 'npm'
}

function venvBin(tool) {
  const candidate = IS_WIN
    ? path.join(AGENT_DIR, '.venv', 'Scripts', `${tool}.exe`)
    : path.join(AGENT_DIR, '.venv', 'bin', tool)
  return existsSync(candidate) ? candidate : tool
}

const task = process.argv[2] ?? 'help'

switch (task) {
  case 'backend':
    run(mvnwCommand(), ['spring-boot:run'], BACKEND_DIR)
    break
  case 'frontend':
    run(npmCommand(), ['start'], FRONTEND_DIR)
    break
  case 'agent':
    run(
      venvBin('uvicorn'),
      ['agent_copilot:app', '--app-dir', AGENT_DIR, '--host', '0.0.0.0', '--port', '8000'],
      ROOT_DIR
    )
    break
  case 'build:jar': {
    run(npmCommand(), ['run', 'build'], FRONTEND_DIR)
    run(mvnwCommand(), ['clean', 'package', '-DskipTests'], BACKEND_DIR)
    const builtJar = path.join(BACKEND_DIR, 'target', 'TrustMesh.jar')
    const rootJar = path.join(ROOT_DIR, 'TrustMesh.jar')
    copyFileSync(builtJar, rootJar)
    console.log(`\n[trustmesh] Packaged standalone JAR: ${rootJar}`)
    console.log('[trustmesh] Run with: java -jar TrustMesh.jar\n')
    break
  }
  case 'test':
    run(venvBin('pytest'), ['agent-service', '-v'], ROOT_DIR)
    run(mvnwCommand(), ['test'], BACKEND_DIR)
    run(npmCommand(), ['run', 'lint'], FRONTEND_DIR)
    run(npmCommand(), ['run', 'build'], FRONTEND_DIR)
    break
  default:
    console.log('Usage: node scripts/run.mjs <backend|frontend|agent|build:jar|test>')
    process.exit(1)
}
