package dev.distributedsystems.bulletinboard.api;

/**
 * MessageException
 */
public class MessageException extends Exception {

 private String message;

 public MessageException(String message) {
   super(message);
   this.message = message;
 }

 public String get_message() {
   return this.message;
 }
}
