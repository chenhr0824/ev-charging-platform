<script setup>
import { computed, onMounted, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import { getAccounts, getAccountRoles, getPermissions, getRolePermissions, getRoles, updateAccountRoles, updateRolePermissions } from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { pageData, payload } from '../../utils/api.js'
import { errorMessage, errorTitle } from '../../utils/apiError.js'
import { commonStatuses, permissionLabel } from '../../utils/labels.js'
import { showToast } from '../../composables/useToast.js'

const accountPage = ref(1)
const accountPageSize = 20
async function readAll(fetcher) {
  const first = pageData(await fetcher({ page: 1, pageSize: 100 }))
  const pages = Math.ceil(first.total / 100)
  const rest = await Promise.all(Array.from({ length: Math.max(0, pages - 1) }, (_, i) => fetcher({ page: i + 2, pageSize: 100 }).then(pageData)))
  return [first, ...rest].flatMap(page => page.items)
}
const { data, loading, error, load } = useResource(async (page) => {
  const [roles, permissions, accounts] = await Promise.all([readAll(getRoles), readAll(getPermissions), getAccounts({ page, pageSize: accountPageSize }).then(pageData)])
  const [roleResults, accountResults] = await Promise.all([
    Promise.all(roles.map(role => getRolePermissions(role.id).then(payload))),
    Promise.all(accounts.items.map(account => getAccountRoles(account.id).then(payload)))
  ])
  return { roles, permissions, accounts, grants: Object.fromEntries(roleResults.map(item => [String(item.roleId), item.permissionIds])), accountRoles: Object.fromEntries(accountResults.map(item => [String(item.accountId), item.roleIds])) }
})
function loadPage() { return load(accountPage.value) }
function changeAccountPage(page) { accountPage.value = page; loadPage() }
onMounted(loadPage)
const businessRoles = computed(() => data.value?.roles ?? [])
const permissions = computed(() => [...(data.value?.permissions ?? [])].sort((a, b) => (a.sortOrder - b.sortOrder) || a.permissionCode.localeCompare(b.permissionCode)))
const roleById = computed(() => new Map(businessRoles.value.map(role => [String(role.id), role])))
const accounts = computed(() => data.value?.accounts?.items ?? [])
const savingRoles = ref(new Set())
const savingCell = ref('')
const grants = computed(() => data.value?.grants ?? {})
const accountRoles = computed(() => data.value?.accountRoles ?? {})
function cellKey(role, permission) { return `${role.id}:${permission.id}` }
function isOn(role, permission) { return (grants.value[String(role.id)] ?? []).map(String).includes(String(permission.id)) }
async function toggle(role, permission) {
  if (savingRoles.value.has(role.id)) return
  const before = (grants.value[String(role.id)] ?? []).map(String)
  const turningOn = !before.includes(String(permission.id))
  const next = turningOn ? [...before, String(permission.id)] : before.filter(id => id !== String(permission.id))
  if (!window.confirm(`确认${turningOn ? '授予' : '撤销'}「${role.roleName}」的「${permissionLabel(permission.permissionCode)}」权限？`)) return
  savingCell.value = cellKey(role, permission)
  savingRoles.value = new Set(savingRoles.value).add(role.id)
  try {
    const saved = payload(await updateRolePermissions(role.id, next, before))
    data.value.grants[String(role.id)] = saved.permissionIds
    showToast('权限已更新')
  } catch (caught) {
    showToast(`授权更新失败：${errorMessage(caught)}`)
    await loadPage()
  } finally {
    savingCell.value = ''
    const pending = new Set(savingRoles.value); pending.delete(role.id); savingRoles.value = pending
  }
}
function rolesOf(account) { return (accountRoles.value[String(account.id)] ?? []).map(id => roleById.value.get(String(id))).filter(Boolean) }
const assignOpen = ref(false)
const assignTarget = ref(null)
const assignSelection = ref(new Set())
const assignError = ref('')
const savingAssign = ref(false)
function openAssign(account) {
  assignTarget.value = account
  assignSelection.value = new Set((accountRoles.value[String(account.id)] ?? []).map(String))
  assignError.value = ''; assignOpen.value = true
}
function toggleAssign(roleId, checked) {
  const next = new Set(assignSelection.value)
  if (checked) next.add(String(roleId)); else next.delete(String(roleId))
  assignSelection.value = next
}
async function saveAssign() {
  if (savingAssign.value || !assignTarget.value) return
  const before = (accountRoles.value[String(assignTarget.value.id)] ?? []).map(String)
  const next = [...assignSelection.value]
  const label = id => roleById.value.get(id)?.roleName ?? `#${id}`
  const added = next.filter(id => !before.includes(id)).map(label)
  const removed = before.filter(id => !next.includes(id)).map(label)
  if (!added.length && !removed.length) { assignOpen.value = false; return }
  if (!window.confirm(`新增：${added.join('、') || '无'}\n移除：${removed.join('、') || '无'}\n确认保存？`)) return
  savingAssign.value = true; assignError.value = ''
  try {
    const saved = payload(await updateAccountRoles(assignTarget.value.id, next, before))
    data.value.accountRoles[String(assignTarget.value.id)] = saved.roleIds
    assignOpen.value = false; showToast('账号角色已更新')
  } catch (caught) {
    assignError.value = errorMessage(caught)
    if (caught.response?.data?.code === 'VERSION_CONFLICT') { assignOpen.value = false; await loadPage() }
  } finally { savingAssign.value = false }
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
    <StateBlock kind="error" :title="errorTitle(error)" :message="errorMessage(error)" action-label="重试" @action="loadPage" />
  </div>
  <div v-else class="grid">
    <div class="panel s5">
      <div class="panel-head">
        <span class="panel-title">业务角色</span>
        <span class="panel-hint">角色目录</span>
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
      <div class="notice" style="margin-bottom: 14px"><AppIcon name="info" :size="16" /><span>当前授权从服务端读取；保存前核对变化。其他账号同时修改时，请刷新后重试。</span></div>
      <div class="matrix">
        <table>
          <thead>
            <tr>
              <th>角色</th>
              <th v-for="permission in permissions" :key="permission.id" class="perm-head"
                :title="`${permission.permissionName} · ${permission.permissionCode}`">{{ permissionLabel(permission.permissionCode) }}</th>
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
        <span class="panel-hint">账号目录 · 变更写入服务端</span>
      </div>
      <p class="mini-note" style="margin-bottom: 12px">
        账号与已分配角色均从服务端读取。
      </p>
      <div class="table-wrap account-list">
        <table>
          <thead><tr><th>账号</th><th>类型</th><th>已分配角色</th><th>状态</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="account in accounts" :key="account.id">
              <td class="mono">
                <b>{{ account.username }}</b>
                <div class="cell-sub">accountId {{ account.id }} · {{ account.accountType }}</div>
              </td>
              <td><span class="badge" :class="account.accountType === 'FLEET' ? 'b-info' : account.accountType === 'OWNER' ? 'b-ok' : 'b-neutral'">{{ account.accountType }}</span></td>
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
      <PagerBar :total="data?.accounts?.total ?? 0" :page="accountPage" :page-size="accountPageSize" @change="changeAccountPage" />
    </div>
  </div>

  <BaseDrawer :open="assignOpen" title="分配角色" @close="assignOpen = false">
    <div class="form-grid">
      <p class="form-hint" style="margin-top: 0">
        账号 <b class="mono">{{ assignTarget?.username }}</b> · {{ assignTarget?.accountType }} · accountId {{ assignTarget?.id }}
      </p>
      <label v-for="role in businessRoles" :key="role.id" class="switch">
        <input type="checkbox" :checked="assignSelection.has(String(role.id))"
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
