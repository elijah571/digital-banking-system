export const CATEGORIES = [
  ['TRANSFER', 'A transfer'],
  ['CARD_DEPOSIT', 'Adding money by card'],
  ['WITHDRAWAL', 'A withdrawal'],
  ['ACCOUNT', 'My account is blocked or wrong'],
  ['IDENTITY', 'Identity check or upgrade'],
  ['FRAUD', 'Report fraud'],
  ['COMPLAINT', 'Make a complaint'],
  ['APP_PROBLEM', 'The app or website has a problem'],
  ['OTHER', 'Something else'],
];

export const categoryLabel = (value) => CATEGORIES.find(([key]) => key === value)?.[1] || 'Something else';

/** What the customer and the staff each read. "Waiting" means: the staff must do something. */
export const ticketState = (status, staff) =>
  ({
    WAITING: [staff ? 'Waiting for us' : 'We are working on it', 'amber'],
    ANSWERED: [staff ? 'Answered' : 'We answered', 'green'],
    CLOSED: ['Closed', 'slate'],
  })[status] || [status, 'slate'];
