package block.block;

import java.awt.Component;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JOptionPane;

public class BlockAdmission {

    private final BlockTrustStore trustStore;
    private final Component parent;

    public BlockAdmission(
            BlockTrustStore trustStore,
            Component parent) {

        this.trustStore =
                trustStore;

        this.parent =
                parent;
    }

    public List<BlockPackage> admitAll(
            List<BlockPackage> packages) {

        List<BlockPackage> admitted =
                new ArrayList<>();

        for (BlockPackage blockPackage :
                packages) {

            try {

                if (admit(blockPackage)) {
                    admitted.add(
                            blockPackage
                    );
                }

            } catch (Exception | Error ex) {

                blockPackage.addDiagnostic(
                        BlockPhase.ADMISSION,
                        "Admission failed",
                        ex
                );

                System.err.println(
                        "[BLOCK] Admission failed for "
                        + blockPackage.name()
                );

                ex.printStackTrace();
            }
        }

        return admitted;
    }

    public boolean admit(
            BlockPackage blockPackage)
            throws IOException {

        String fingerprint =
                BlockFingerprint.fingerprint(
                        blockPackage
                );

        blockPackage.addDiagnostic(
                BlockPhase.ADMISSION,
                "Fingerprint: "
                + BlockFingerprint.ALGORITHM
                + ":"
                + fingerprint
        );

        if (trustStore.trusts(
                blockPackage.name(),
                fingerprint)) {

            blockPackage.addDiagnostic(
                    BlockPhase.ADMISSION,
                    "Previously approved fingerprint"
            );

            return true;
        }

        BlockTrustStore.TrustEntry previous =
                trustStore.entry(
                        blockPackage.name()
                );

        boolean changed =
                previous != null;

        boolean approved =
                askForApproval(
                        blockPackage,
                        fingerprint,
                        previous,
                        changed
                );

        if (!approved) {

            blockPackage.addDiagnostic(
                    BlockPhase.ADMISSION,
                    "User rejected Block"
            );

            System.err.println(
                    "[BLOCK] Rejected: "
                    + blockPackage.name()
            );

            return false;
        }

        /*
         * Only replace the old trusted fingerprint AFTER
         * the operator approves the new one.
         */
        trustStore.trust(
                blockPackage.name(),
                fingerprint
        );

        blockPackage.addDiagnostic(
                BlockPhase.ADMISSION,
                changed
                        ? "Modified Block approved"
                        : "New Block approved"
        );

        return true;
    }

    private boolean askForApproval(
            BlockPackage blockPackage,
            String fingerprint,
            BlockTrustStore.TrustEntry previous,
            boolean changed) {

        StringBuilder message =
                new StringBuilder();

        message.append(
                "This Block may execute code with the same "
                + "permissions as Zombie.\n\n"
        );

        message.append(
                "Blocks are code, not content. "
                + "Only load Blocks you trust.\n\n"
        );

        if (blockPackage.type
                == BlockType.GRAVE) {

            message.append(
                    "This is a Grave Block. Graves execute "
                    + "before Zombie raises the target and may "
                    + "extend or modify Zombie itself.\n\n"
            );
        }

        if (changed) {

            message.append(
                    "WARNING: This Block has changed since "
                    + "the version you previously approved.\n\n"
            );
        } else {

            message.append(
                    "Zombie has not seen this Block before.\n\n"
            );
        }

        message.append(
                "Block: "
                + blockPackage.name()
                + "\n"
        );

        message.append(
                "Type: "
                + blockPackage.type
                + "\n"
        );

        message.append(
                "Algorithm: "
                + BlockFingerprint.ALGORITHM
                + "\n"
        );

        message.append(
                "Fingerprint:\n"
                + fingerprint
                + "\n\n"
        );

        if (changed
                && previous != null) {

            message.append(
                    "Previously approved fingerprint:\n"
                    + previous.fingerprint
                    + "\n\n"
            );
        }

        message.append(
                "The checksum only tells you whether this is "
                + "the same Block you previously approved, "
                + "provided a previously approved Block hasn't "
                + "compromised this system. It does not make "
                + "the Block safe.\n\n"
        );

        message.append(
                "Load this Block?"
        );

        Object[] options = {
            "Yes",
            "No",
            "Zoinks!"
        };

        int choice =
                JOptionPane.showOptionDialog(
                        parent,
                        message.toString(),
                        "Block Security Warning",
                        JOptionPane.YES_NO_CANCEL_OPTION,
                        JOptionPane.WARNING_MESSAGE,
                        null,
                        options,
                        options[1]
                );

        /*
         * Yes is the ONLY affirmative path.
         *
         * No, Zoinks!, closing the window, or any weird
         * unexpected JOptionPane result all mean NO.
         */
        return choice == 0;
    }
}