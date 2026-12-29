import React from 'react';
import PropTypes from 'prop-types';
import { Trash2 } from 'lucide-react';
import { Modal } from '../modals/Modal';
import { Button } from '../buttons/Button';
import { localTime } from '../../utils/time';

/** One notice, with its whole text. */
export function NoticeModal({ notice, onClose, onDelete, onFollow }) {
  return (
    <Modal onClose={onClose} title={notice.title} subtitle={localTime(notice.createdAt)}>
      <p className="max-h-[50vh] overflow-y-auto whitespace-pre-wrap break-words text-sm leading-6 text-slate-700">{notice.message}</p>
      <div className="mt-6 flex flex-wrap gap-2">
        {notice.link && <Button onClick={() => onFollow(notice)}>Open the ticket</Button>}
        <Button variant="secondary" onClick={onClose}>Close</Button>
        <Button variant="subtle" className="text-rose-700" onClick={() => onDelete(notice)}><Trash2 size={14} /> Delete</Button>
      </div>
    </Modal>
  );
}

NoticeModal.propTypes = {
  notice: PropTypes.object.isRequired,
  onClose: PropTypes.func.isRequired,
  onDelete: PropTypes.func.isRequired,
  onFollow: PropTypes.func.isRequired,
};

export default NoticeModal;
