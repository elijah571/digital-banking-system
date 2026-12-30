import React, { useState } from 'react';
import { UserCog } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Panel } from '../../components/common/Panel';
import { Field } from '../../components/common/Field';
import { Button } from '../../components/buttons/Button';
import { ListPanel } from '../../components/common/ListPanel';
import { ListFilters } from '../../components/common/ListFilters';
import { ApprovalDecisionModal } from '../../components/modals/ApprovalDecisionModal';
import { StatusBadge } from '../../components/feedback/StatusBadge';
import { useCreateStaffMutation, useUpdateUserMutation, useUsersQuery } from '../../store/api';
import { hasPermission, roleLabel, staffRoles } from '../../utils/permissions';
import { localTime } from '../../utils/time';
import { named, newest, oldest, useList } from '../../utils/useList';

const SORTS = [newest('createdAt'), oldest('createdAt'), named((user) => user.fullName), ['ROLE', 'Role A to Z', named((user) => roleLabel(user.role))[2]]];
const normal = (role) => (role === 'ADMIN' ? 'ROLE_SUPER_ADMIN' : role);

/** Staff only. Giving access waits for a second super admin; taking access away works at once. The backend enforces both. */
export function StaffPage({ currentUser, showToast, setView }) {
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [role, setRole] = useState('ROLE_CUSTOMER_SUPPORT');
  const [formError, setFormError] = useState('');
  const [change, setChange] = useState(null);
  const [error, setError] = useState('');
  const mayManage = hasPermission(currentUser, 'admin.users.manage');
  const query = useUsersQuery(undefined, { skip: !hasPermission(currentUser, 'admin.users.read'), refetchOnMountOrArgChange: true });
  const [update, updateState] = useUpdateUserMutation();
  const [create, createState] = useCreateStaffMutation();
  const users = query.data || [];
  const { rows: staff, total, tools, pager } = useList(users.filter((user) => user.role !== 'USER'), {
    textOf: (user) => `${user.fullName} ${user.email} ${roleLabel(user.role)} ${user.enabled ? 'active' : 'disabled'}`,
    sorts: SORTS,
  });

  const ask = (user, body, title, effect) => {
    setError('');
    setChange({ user, body, title, effect });
  };

  const addStaff = (event) => {
    event.preventDefault();
    const person = users.find((user) => user.email.toLowerCase() === email.trim().toLowerCase());
    if (person && person.role !== 'USER') return setFormError('This person is already on the staff list. Change their role there.');
    setFormError('');
    const effect = 'Another super admin must approve this on the Approvals page.';
    if (person) return ask(person, { role }, 'Give this person staff access', `${effect} They keep their password.`);
    return ask({ fullName: name.trim(), email: email.trim(), role: null }, { role }, 'Create a staff login', `${effect} Then this person gets an email with a link to choose a password.`);
  };

  const confirm = async () => {
    setError('');
    try {
      const result = change.user.id
        ? await update({ id: change.user.id, body: change.body }).unwrap()
        : await create({ fullName: change.user.fullName, email: change.user.email, role: change.body.role }).unwrap();
      showToast?.(result?.status === 'PENDING'
        ? 'Sent. Another super admin must approve it.'
        : `${change.user.fullName} was updated.`, 'success');
      setChange(null);
      setName('');
      setEmail('');
    } catch (failure) {
      setError(failure?.data?.detail || 'The change could not be saved. Refresh and try again.');
    }
  };

  return (
    <div className="fade-in">
      <PageHeader title="Staff" description="Everyone who can open the admin side, and what their role is."
        actions={<Button variant="secondary" onClick={() => setView('approvals')}>Open approvals</Button>} />

      {mayManage && (
        <Panel className="mb-5 p-5">
          <form onSubmit={addStaff} className="grid gap-4 md:grid-cols-2 lg:grid-cols-[1.2fr_1.4fr_1fr_auto] lg:items-end">
            <Field label="Full name" value={name} maxLength={100} onChange={(event) => { setName(event.target.value); setFormError(''); }} required />
            <Field label="Email" type="email" value={email} onChange={(event) => { setEmail(event.target.value); setFormError(''); }} required />
            <Field label="Role" as="select" value={role} onChange={(event) => setRole(event.target.value)}>
              {staffRoles.filter(([value]) => value !== 'USER').map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </Field>
            <Button type="submit" className="h-[44px]" disabled={query.isLoading}>Add staff</Button>
          </form>
          {formError && <p role="alert" className="mt-3 rounded-xl bg-rose-50 p-3 text-xs text-rose-700">{formError}</p>}
        </Panel>
      )}

      <ListFilters {...tools} placeholder="Name, email or role" />
      <ListPanel title={`${total} staff`} icon={UserCog} query={query} rows={staff} pager={pager} empty="Nobody matches">
        <ul className="divide-y divide-slate-100">
          {staff.map((user) => {
            const self = user.id === currentUser?.id;
            return (
              <li key={user.id} className="flex flex-col gap-3 px-5 py-4 lg:flex-row lg:items-center lg:justify-between">
                <div className="min-w-0 text-xs leading-5 text-slate-500">
                  <p className="break-words text-sm font-bold text-ink">{user.fullName}{self ? ' (you)' : ''}</p>
                  <p className="break-all">{user.email} · since {localTime(user.createdAt)}</p>
                </div>
                <div className="flex flex-wrap items-center gap-3">
                  <StatusBadge tone={user.enabled ? 'green' : 'red'}>{user.enabled ? 'Active' : 'Disabled'}</StatusBadge>
                  {mayManage && !self ? (
                    <>
                      <select aria-label={`Role for ${user.fullName}`} value={normal(user.role)} className="min-h-10 rounded-xl border border-slate-200 bg-white px-3 text-xs"
                        onChange={(event) => {
                          const next = event.target.value;
                          ask(user, { role: next }, next === 'USER' ? 'Remove staff access' : 'Ask for a new role', next === 'USER'
                            ? 'This works at once. They become a normal customer and are signed out.'
                            : 'Nothing changes until another super admin approves this on the Approvals page.');
                        }}>
                        {staffRoles.map(([value, label]) => <option key={value} value={value}>{value === 'USER' ? 'Customer (no staff access)' : label}</option>)}
                      </select>
                      <Button variant="secondary" onClick={() => ask(user, { enabled: !user.enabled }, user.enabled ? 'Disable this person' : 'Ask to enable this person',
                        user.enabled ? 'This works at once. They are signed out and cannot log in.' : 'Nothing changes until another super admin approves this on the Approvals page.')}>
                        {user.enabled ? 'Disable' : 'Enable'}
                      </Button>
                    </>
                  ) : (
                    <StatusBadge tone="slate">{roleLabel(user.role)}</StatusBadge>
                  )}
                </div>
              </li>
            );
          })}
        </ul>
      </ListPanel>

      {change && (
        <ApprovalDecisionModal
          decision={{ type: 'approve', title: change.title, effect: change.effect, confirmLabel: 'Continue' }}
          facts={[
            ['Person', change.user.fullName],
            ['Email', change.user.email],
            ...(change.user.role ? [['Role now', roleLabel(change.user.role)]] : []),
            change.body.role ? ['New role', roleLabel(change.body.role)] : ['Login', change.body.enabled ? 'Enable' : 'Disable'],
          ]}
          onClose={() => setChange(null)}
          onConfirm={confirm}
          isLoading={updateState.isLoading || createState.isLoading}
          error={error}
        />
      )}
    </div>
  );
}

export default StaffPage;
