<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import StateBlock from '../../components/StateBlock.vue'
import { getPermissions, getRoles, updateAccountRoles, updateRolePermissions } from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { pageData } from '../../utils/api.js'
import { errorMessage, errorTitle } from '../../utils/apiError.js'
import { commonStatuses, demoAccounts, demoGrants, roleMeta } from '../../utils/labels.js'
import { showToast } from '../../composables/useToast.js'

const { data, loading, error, load } = useResource(() => Promise.all([
  getRoles({ page: 1, pageSize: 100 }),
  getPermissions({ page: 1, pageSize: 100 })
]).then(([roleResponse, permissionResponse]) => {
  const rolePage = pageData(roleResponse)
  const permissionPage = pageData(permissionResponse)
  return {
    roles: rolePage.items,
    permissions: permissionPage.items,
    roleTotal: rolePage.total,
    permissionTotal: permissionPage.total
  }
}))

const roleOrder = ['OWNER', 'FLEET', 'OPS', 'FINANCE_PLATFORM', 'FINANCE_OPERATOR', 'ADMIN']
const businessRoles = computed(() => {
  const roles = data.value?.roles ?? []
  const filtered = roles.filter((role) => roleMeta[role.roleCode])
  const list = filtered.length ? filtered : roles
  return [...list].sort((left, right) => {
    const leftIndex = roleOrder.indexOf(left.roleCode)
    const rightIndex = roleOrder.indexOf(right.roleCode)
    return (leftIndex === -1 ? 99 : leftIndex) - (rightIndex === -1 ? 99 : rightIndex)
  })
})
const permissions = computed(() => [...(data.value?.permissions ?? [])].sort((left, right) =>
  (left.sortOrder - right.sortOrder) || left.permissionCode.localeCompare(right.permissionCode)))
const roleById = computed(() => new Map((data.value?.roles ?? []).map((role) => [String(role.id), role])))
const truncated = computed(() => (data.value?.roleTotal ?? 0) > (data.value?.roles?.length ?? 0)
  || (data.value?.permissionTotal ?? 0) > (data.value?.permissions?.length ?? 0))

const grants = ref({})
const accountRoles = ref({})
let initialized = false

onMounted(load)

watch(data, (value) => {
  if (!value || initialized) return
  initialized = true
  const knownCodes = new Set(value.permissions.map((permission) => permission.permissionCode))
  const nextGrants = {}
  value.roles.forEach((role) => {
    nextGrants[role.roleCode] = new Set((demoGrants[role.roleCode] ?? []).filter((code) => knownCodes.has(code)))
  })
  grants.value = nextGrants
  const nextAccounts = {}
  demoAccounts.forEach((account) => {
    const role = value.roles.find((item) => item.roleCode === account.role)
    nextAccounts[account.accountId] = role ? [role.id] : []
  })
  accountRoles.value = nextAccounts
}, { immediate: true })

const savingRoles = ref(new Set())
const savingCell = ref('')

function cellKey(role, permission) {
  return `${role.id}:${permission.id}`
}

function isOn(role, permission) {
  return grants.value[role.roleCode]?.has(permission.permissionCode) ?? false
}

async function toggle(role, permission) {
  if (savingRoles.value.has(role.id)) return
  const before = new Set(grants.value[role.roleCode] ?? [])
  const next = new Set(before)
  const turningOn = !next.has(permission.permissionCode)
  if (turningOn) next.add(permission.permissionCode)
  else next.delete(permission.permissionCode)
  grants.value = { ...grants.value, [role.roleCode]: next }
  const key = cellKey(role, permission)
  savingCell.value = key
  savingRoles.value = new Set(savingRoles.value).add(role.id)
  try {
    const ids = permissions.value
      .filter((item) => next.has(item.permissionCode))
      .map((item) => item.id)
    await updateRolePermissions(role.id, ids)
    showToast(`已${turningOn ? '授予' : '撤销'}「${role.roleName}」${permission.permissionCode}`)
  } catch (caught) {
    grants.value = { ...grants.value, [role.roleCode]: before }
    showToast(`授权更新失败：${errorMessage(caught)}`)
  } finally {
    savingCell.value = ''
    const pending = new Set(savingRoles.value)
    pending.delete(role.id)
    savingRoles.value = pending
  }
}

function rolesOf(account) {
  return (accountRoles.value[account.accountId] ?? [])
    .map((roleId) => roleById.value.get(String(roleId)))
    .filter(Boolean)
}

const assignOpen = ref(false)
const assignTarget = ref(null)
const assignSelection = ref(new Set())
const assignError = ref('')
const savingAssign = ref(false)

function openAssign(account) {
  assignTarget.value = account
  assignSelection.value = new Set(accountRoles.value[account.accountId] ?? [])
  assignError.value = ''
  assignOpen.value = true
}

function toggleAssign(roleId, checked) {
  const next = new Set(assignSelection.value)
  if (checked) next.add(roleId)
  else next.delete(roleId)
  assignSelection.value = next
}

async function saveAssign() {
  if (savingAssign.value || !assignTarget.value) return
  assignError.value = ''
  if (!assignSelection.value.size) {
    assignError.value = '至少保留一个角色，避免账号失去全部业务权限。'
    return
  }
  savingAssign.value = true
  try {
    await updateAccountRoles(assignTarget.value.accountId, [...assignSelection.value])
    accountRoles.value = {
      ...accountRoles.value,
      [assignTarget.value.accountId]: [...assignSelection.value]
    }
    assignOpen.value = false
    showToast('账号角色已更新，既有会话的后续请求按最新权限校验')
  } catch (caught) {
    assignError.value = errorMessage(caught)
  } finally {
    savingAssign.value = false
  }
}
</script>

<template>
  <div class="page-head">
    <div>
      <h1>授权管理</h1>
      <p class="page-sub">角色权限分配（security:manage）；账号、角色或授权变更后，既有会话后续请求校验最新权限。</p>
    </div>
  </div>

  <div v-if="loading" class="grid">
    <div class="panel s5">
      <div class="skeleton"><div class="sk lg w60" /><div class="sk w100" /><div class="sk w80" /></div>
    </div>
    <div class="panel s7">
      <div class="skeleton"><div class="sk lg w60" /><div class="sk w100" /><div class="sk w100" /></div>
    </div>
  </div>
  <div v-else-if="error" class="panel">
    <StateBlock kind="error" :title="errorTitle(error)" :message="errorMessage(error)" action-label="重试" @action="load" />
  </div>
  <div v-else class="grid">
    <div class="panel s5">
      <div class="panel-head">
        <span class="panel-title">业务角色</span>
        <span class="panel-hint">sys_role{{ truncated ? ' · 仅前 100 项' : '' }}</span>
      </div>
      <div class="table-wrap">
        <table>
          <thead><tr><th>角色</th><th>编码</th><th>状态</th></tr></thead>
          <tbody>
            <tr v-for="role in businessRoles" :key="role.id">
              <td><b>{{ role.roleName }}</b></td>
              <td class="mono cell-sub">{{ role.roleCode }}</td>
              <td>
                <span class="badge" :class="(commonStatuses[role.status] ?? {}).tone ?? 'b-neutral'">
                  {{ (commonStatuses[role.status] ?? {}).label ?? role.status }}
                </span>
              </td>
            </tr>
            <tr v-if="!businessRoles.length" class="table-empty">
              <td colspan="3"><StateBlock title="未读取到业务角色" message="请确认已导入 membership_rbac.sql。" icon="roles" /></td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="panel s7">
      <div class="panel-head">
        <span class="panel-title">角色 × 权限矩阵</span>
        <span class="panel-hint">勾选即授权（写入服务端）</span>
      </div>
      <div class="notice warn" style="margin-bottom: 14px">
        <AppIcon name="alert" :size="16" />
        <span>契约未提供“角色已有权限”读取接口；矩阵初值按演示授权脚本 <b class="mono">membership_rbac.sql</b> 载入，保存后以服务端为准。保存某角色时会提交该角色的完整权限集合。</span>
      </div>
      <div class="matrix">
        <table>
          <thead>
            <tr>
              <th>角色</th>
              <th v-for="permission in permissions" :key="permission.id" class="perm-head"
                :title="`${permission.permissionName} · ${permission.permissionCode}`">{{ permission.permissionCode }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="role in businessRoles" :key="role.id">
              <td>
                <b>{{ role.roleName }}</b>
                <div class="cell-sub mono">{{ role.roleCode }}</div>
              </td>
              <td v-for="permission in permissions" :key="permission.id">
                <button class="tick" :class="{ on: isOn(role, permission), 'tick-saving': savingRoles.has(role.id) }"
                  type="button" :disabled="savingRoles.has(role.id)"
                  :aria-pressed="isOn(role, permission)"
                  :aria-label="`${role.roleName} ${permission.permissionName} ${isOn(role, permission) ? '已授权，点击撤销' : '未授权，点击授予'}`"
                  :title="`${permission.permissionName} (${permission.permissionCode})`"
                  @click="toggle(role, permission)">
                  <AppIcon v-if="isOn(role, permission)" name="check" :size="12" />
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="mini-note" style="margin-top: 10px">
        保存过程中该角色的整行勾选会暂时锁定，避免并发覆盖；权限在后续请求即时生效。
        <span v-if="savingCell" class="perm-state" style="margin-left: 6px"><span class="saved-dot" />保存中…</span>
      </p>
    </div>

    <div class="panel s12">
      <div class="panel-head">
        <span class="panel-title">账号授权</span>
        <span class="panel-hint">演示账号目录 · 变更写入服务端</span>
      </div>
      <p class="mini-note" style="margin-bottom: 12px">
        账号类型仅 OWNER / FLEET / STAFF；目录取自演示种子，当前契约未提供账号列表查询接口。
      </p>
      <div class="table-wrap account-list">
        <table>
          <thead><tr><th>账号</th><th>类型</th><th>已分配角色</th><th>状态</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="account in demoAccounts" :key="account.accountId">
              <td class="mono">
                <b>{{ account.label }}</b>
                <div class="cell-sub">accountId {{ account.accountId }} · {{ account.kind }}</div>
              </td>
              <td><span class="badge" :class="account.type === 'FLEET' ? 'b-info' : account.type === 'OWNER' ? 'b-ok' : 'b-neutral'">{{ account.type }}</span></td>
              <td>
                <div class="account-roles">
                  <span v-for="role in rolesOf(account)" :key="role.id" class="badge b-ok">{{ role.roleName }}</span>
                  <span v-if="!rolesOf(account).length" class="badge b-warn">未分配</span>
                </div>
              </td>
              <td>
                <span class="badge" :class="(commonStatuses[account.status] ?? {}).tone ?? 'b-neutral'">
                  {{ (commonStatuses[account.status] ?? {}).label ?? account.status }}
                </span>
              </td>
              <td><button class="link-btn" type="button" @click="openAssign(account)">分配角色</button></td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </div>

  <BaseDrawer :open="assignOpen" title="分配角色" @close="assignOpen = false">
    <div class="form-grid">
      <p class="form-hint" style="margin-top: 0">
        账号 <b class="mono">{{ assignTarget?.label }}</b> · {{ assignTarget?.kind }} · accountId {{ assignTarget?.accountId }}
      </p>
      <label v-for="role in businessRoles" :key="role.id" class="switch">
        <input type="checkbox" :checked="assignSelection.has(role.id)"
          @change="toggleAssign(role.id, $event.target.checked)" />
        <span class="track" />
        <span style="font-size: 13px; font-weight: 600">
          {{ role.roleName }} <span class="mono cell-sub">{{ role.roleCode }}</span>
        </span>
      </label>
      <p class="form-hint">保存后服务端立即更新账号角色；既有会话下一次请求按最新权限校验，不沿用旧授权。</p>
      <p v-if="assignError" class="form-error" role="alert">{{ assignError }}</p>
    </div>
    <template #foot>
      <button class="btn" type="button" @click="assignOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="savingAssign" @click="saveAssign">
        {{ savingAssign ? '保存中…' : '保存授权' }}
      </button>
    </template>
  </BaseDrawer>
</template>
