package com.winlator.xserver.requests;

import static com.winlator.xserver.Keyboard.KEYSYMS_PER_KEYCODE;
import static com.winlator.xserver.XClientRequestHandler.RESPONSE_CODE_SUCCESS;

import com.winlator.xconnector.XInputStream;
import com.winlator.xconnector.XOutputStream;
import com.winlator.xconnector.XStreamLock;
import com.winlator.xserver.Keyboard;
import com.winlator.xserver.XClient;
import com.winlator.xserver.errors.BadValue;
import com.winlator.xserver.errors.XRequestError;

import java.io.IOException;

public abstract class KeyboardRequests {
    /**
     * Replies with the keymap's keysyms per keycode (Keyboard.getKeysymsPerKeycode) for each of the count keycodes from
     * firstKeycode, as the protocol has it.
     */
    public static void getKeyboardMapping(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        int firstKeycode = inputStream.readUnsignedByte();
        int count = inputStream.readUnsignedByte();
        inputStream.skip(2);
        if (firstKeycode < Keyboard.MIN_KEYCODE || firstKeycode + count - 1 > Keyboard.MAX_KEYCODE) throw new BadValue(firstKeycode);

        Keyboard keyboard = client.xServer.keyboard;
        byte keysymsPerKeycode = keyboard.getKeysymsPerKeycode();
        try (XStreamLock lock = outputStream.lock()) {
            outputStream.writeByte(RESPONSE_CODE_SUCCESS);
            outputStream.writeByte(keysymsPerKeycode);
            outputStream.writeShort(client.getSequenceNumber());
            outputStream.writeInt(count * keysymsPerKeycode);
            outputStream.writePad(24);

            for (int keycode = firstKeycode; keycode < firstKeycode + count; keycode++) {
                int first = (keycode - Keyboard.MIN_KEYCODE) * KEYSYMS_PER_KEYCODE;
                for (int i = first; i < first + keysymsPerKeycode; i++) {
                    outputStream.writeInt(keyboard.keysyms[i]);
                }
            }
        }
    }

    /**
     * Replies with one keycode per modifier: none, but Mode_switch's (Keyboard.MODE_SWITCH_KEYCODE) on Mod5, which lets
     * clients type the second group of keysyms a hardware keyboard's layout puts on the keymap.
     */
    public static void getModifierMapping(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        try (XStreamLock lock = outputStream.lock()) {
            outputStream.writeByte(RESPONSE_CODE_SUCCESS);
            outputStream.writeByte((byte)1);
            outputStream.writeShort(client.getSequenceNumber());
            outputStream.writeInt(2);
            outputStream.writePad(24);
            // Shift, Lock, Control, Mod1 to Mod4, Mod5
            outputStream.writePad(7);
            outputStream.writeByte(Keyboard.MODE_SWITCH_KEYCODE);
        }
    }
}