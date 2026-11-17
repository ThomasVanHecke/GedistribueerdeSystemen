package dev.distributedsystems.bulletinboard.api;

import java.io.Serializable;

/**
 * Message
 */
public class Message implements Serializable {

  private static final long serialVersionUID = 1L;

  private String value;
  private int next_mailbox_idx;
  private String next_message_tag;

  public Message(String value, int next_mailbox_idx, String next_message_tag) {
    this.value = value;
    this.next_mailbox_idx = next_mailbox_idx;
    this.next_message_tag = next_message_tag;
  }

  public String get_value() {
    return this.value;
  }

  public int get_next_mailbox_idx() {
    return this.next_mailbox_idx;
  }

  public String get_next_message_tag() {
    return this.next_message_tag;
  }

  @Override
  public String toString() {
    return "Message{value='" + value + "', next_mailbox_idx=" + next_mailbox_idx
        + ", next_message_tag='" + next_message_tag + "'}";
  }
}
