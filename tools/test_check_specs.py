"""Check that a status update cannot silently lose a requirement."""
import unittest
from unittest.mock import patch

import check_specs


class HandoffTests(unittest.TestCase):
    def test_requirement_numbers_are_scoped_to_each_feature(self):
        ids = ['001 FR-001', '002 FR-001', 'NFR-001']
        rows = ['| 001 FR-001 | Home | Complete | Unit test |',
                '| 002 FR-001 | Themes | In progress | Check on panel |',
                '| NFR-001 | Startup | Pending | Measure cold start |',
                '| Functional | 1 | 1 | 0 | 2 |',
                '| Non-functional | 0 | 0 | 1 | 1 |']
        doc = '\n'.join(rows)
        with patch.dict(check_specs.COUNTS):
            check_specs.check_handoff(doc, ids)
            self.assertEqual(check_specs.COUNTS['tracked requirements'], 3)
        for invalid in (doc.replace(rows[0], ''), doc.replace(rows[1], rows[0]),
                        doc.replace('NFR-001', 'NFR-999'), doc.replace('Pending', 'Unknown'),
                        doc.replace('Check on panel', ''), doc.replace('Pending', 'Complete')):
            with self.subTest(doc=invalid), self.assertRaises(SystemExit):
                check_specs.check_handoff(invalid, ids)
